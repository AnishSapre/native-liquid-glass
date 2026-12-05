package com.nativeliquidglass

/**
 * The liquid glass material, as AGSL shaders (Android 13+). They run as a RenderEffect over
 * the (already blurred) backdrop and do what iOS 26 glass does optically:
 *
 *  - shape: continuous ("squircle") corners like UIKit's, circular ends on capsules
 *  - refraction: near the rim the surface curves like a convex lens, so the backdrop is
 *    sampled further inward and bends around the edge
 *  - chromatic dispersion: red and blue refract slightly differently at the rim
 *  - zoom: the whole lens magnifies (used while pressed / dragged)
 *  - colour: picks up the colour around it, lifts the darks, boosts saturation, a light frost
 *    and an optional tint; optionally turns light or dark from the backdrop's brightness
 *  - specular rim: a thin bright edge line facing the light (which can follow device tilt),
 *    a dimmer one opposite, and a faint glow over the curved bevel
 *  - thickness: a darker edge line and an inner shadow on the side away from the light
 *  - touch light: a soft glow under the finger while pressed
 *
 * [SOURCE] shades one shape; [SHEET_SOURCE] shades up to [SHEET_MAX] shapes in one pass. Both
 * share [COMMON], so they can't drift apart. Every tunable number is a uniform fed from
 * [GlassTuning].
 */
internal object GlassShader {
  /** Most glass shapes one sheet pass draws; more fall back to a layer each. */
  const val SHEET_MAX = 16

  /**
   * Globals and functions both shaders use.
   *
   * uLook  = ambientMix, saturation, lift, edgeDarken
   * uLook2 = innerShadow, highlightLight, highlightDark, backLight
   * uShapeK = cornerExtent, cornerExponent, adaptiveLow, adaptiveHigh
   * uTouchK = touchLight, touchSpread, touchRim, -
   * uLens = refractionCap, bevelCap (x the shape's half short side), lensShape, edgeBlur (px)
   */
  private const val COMMON: String =
      """
uniform shader content;
uniform float uRefraction;
uniform float uBevel;
uniform float uChroma;
uniform float uRimWidth;
uniform float uAmbient;
uniform float2 uLight;
uniform float4 uLook;
uniform float4 uLook2;
uniform float4 uShapeK;
uniform float4 uTouchK;
uniform float4 uLens;

const float3 LUMA = float3(0.2126, 0.7152, 0.0722);

// Superellipse norm of a non-negative vector (n = 2 is the ordinary length).
float pnorm(float2 v, float n) {
  float m = max(v.x, v.y);
  if (m <= 0.0) {
    return 0.0;
  }
  float2 u = v / m;
  return m * pow(pow(u.x, n) + pow(u.y, n), 1.0 / n);
}

// The corner for a shape: x = how far from the corner the curve starts, y = its exponent.
// Near-capsules blend back to circular ends, as iOS draws capsules.
float2 cornerShape(float2 halfSize, float r) {
  float minHalf = min(halfSize.x, halfSize.y);
  float cap = smoothstep(0.75, 1.0, r / max(minHalf, 0.001));
  float ext = min(mix(r * uShapeK.x, r, cap), minHalf);
  return float2(ext, mix(uShapeK.y, 2.0, cap));
}

// Signed distance (approximate off the edge, exact enough on it) to a continuous-corner rect.
float sdShape(float2 p, float2 halfSize, float2 corner) {
  float2 q = abs(p) - halfSize + float2(corner.x);
  return pnorm(max(q, float2(0.0)), corner.y) + min(max(q.x, q.y), 0.0) - corner.x;
}

// The backdrop blurred over a small disc of radius r (7 taps), or sharp when r is tiny. Used
// for iOS's edge blur: clear in the middle, softer towards the rim.
float3 soft(float2 p, float r) {
  if (r < 0.5) {
    return float3(content.eval(p).rgb);
  }
  float3 acc = float3(content.eval(p).rgb);
  for (int i = 0; i < 6; i++) {
    float a = float(i) * 1.0471976;
    acc += float3(content.eval(p + r * float2(cos(a), sin(a))).rgb);
  }
  return acc / 7.0;
}

// Shades one pixel of a glass shape at [origin, origin + size] (shader coordinates), whose
// signed distance there is d. scheme.x = 1 for dark glass, scheme.y = adaptive weight;
// frost = (light, dark); touch = shape-local x, y and strength.
half4 shade(float2 coord, float2 origin, float2 size, float2 corner, float d, float zoom,
            float2 scheme, float2 frost, float4 tint, float3 touch) {
  float2 halfSize = size * 0.5;
  float2 local = coord - origin;
  float2 p = local - halfSize;
  float coverage = clamp(0.5 - d, 0.0, 1.0);

  // Outward surface normal, from the distance field's gradient.
  float e = 0.75;
  float2 n = float2(
      sdShape(p + float2(e, 0.0), halfSize, corner) - sdShape(p - float2(e, 0.0), halfSize, corner),
      sdShape(p + float2(0.0, e), halfSize, corner) - sdShape(p - float2(0.0, e), halfSize, corner));
  float nl = length(n);
  n = nl > 0.0001 ? n / nl : float2(0.0);

  // 0 on the flat top of the glass, 1 at the rim. The bend is a band at the edge; the middle
  // shows what's behind undistorted (like iOS). It scales down for small controls (the caps).
  // lensShape 2 is a circular bevel, steep at the edge; lower values bulge further inward.
  float minHalf = min(halfSize.x, halfSize.y);
  float bevel = max(min(uBevel, minHalf * uLens.y), 1.0);
  float refraction = min(uRefraction, minHalf * uLens.x);
  float t = clamp(1.0 + d / bevel, 0.0, 1.0);
  float profile = 1.0 - sqrt(max(1.0 - pow(t, uLens.z), 0.0));

  float2 center = origin + halfSize;
  float2 base = center + (coord - center) / zoom;
  float2 disp = -n * refraction * profile;
  float2 dc = disp * uChroma;

  // The surrounding colour: one per shape (constant across it, so no streaks), from a 4 x 3
  // grid over the shape and a little around it. A translucent backdrop (a transparent
  // window) is settled on a neutral base.
  float3 neutralScheme = mix(float3(0.96), float3(0.11), scheme.x);
  float3 amb = float3(0.0);
  float2 aLo = origin - float2(uAmbient);
  float2 aSpan = size + float2(2.0 * uAmbient);
  for (int ix = 0; ix < 4; ix++) {
    for (int iy = 0; iy < 3; iy++) {
      half4 s = content.eval(aLo + aSpan * float2((float(ix) + 0.5) / 4.0, (float(iy) + 0.5) / 3.0));
      amb += float3(s.rgb) + (1.0 - float(s.a)) * neutralScheme;
    }
  }
  amb /= 12.0;

  // Light or dark glass: the colour scheme, or (adaptive) the brightness of what's behind.
  float dark = mix(scheme.x, 1.0 - smoothstep(uShapeK.z, uShapeK.w, dot(amb, LUMA)), scheme.y);

  half4 g = content.eval(base + disp);
  // Blur grows across the edge band towards the rim; the flat middle stays sharp.
  float br = uLens.w * t * t;
  float3 c = float3(soft(base + disp + dc, br).r, soft(base + disp, br).g, soft(base + disp - dc, br).b);
  c += (1.0 - float(g.a)) * mix(float3(0.96), float3(0.11), dark);

  // iOS glass picks up the colour of its surroundings, lifts the darks and makes colour more
  // vivid, with only a hint of frost.
  c = mix(c, amb, uLook.x);
  c = mix(c * (1.0 - uLook.z) + uLook.z, c * 0.85, dark);
  c = mix(float3(dot(c, LUMA)), c, uLook.y);
  c = mix(c, mix(float3(1.0), float3(0.0), dark), mix(frost.x, frost.y, dark));
  c = mix(c, tint.rgb, tint.a);

  float facing = dot(n, uLight);
  float away = max(-facing, 0.0);
  // The glass's thickness: a thin darker line right at the edge, where it refracts the most,
  // and an inner shadow over the bevel, both stronger on the side away from the light.
  c *= 1.0 - uLook.w * smoothstep(-uRimWidth * 0.45, 0.0, d) * (0.85 + 0.45 * away);
  c *= 1.0 - uLook2.x * t * t * away;

  float spec = pow(max(facing, 0.0), 1.5) + uLook2.w * pow(away, 1.5);
  // A thin specular line right at the edge (like iOS), plus a faint glow over the bevel.
  float rimT = clamp(1.0 + (d + uRimWidth * 0.45) / uRimWidth, 0.0, 1.0) * (1.0 - smoothstep(-uRimWidth * 0.45, 0.0, d));
  float highlight = mix(uLook2.y, uLook2.z, dark);
  float glow = highlight * (rimT * rimT * (0.3 + 0.7 * spec) * 0.6 + pow(t, 4.0) * spec * 0.1);
  c += glow * (1.0 - 0.35 * dark);

  // Touch light: a soft glow spreading from the finger, and the rim lighting up near it.
  float2 tp = local - touch.xy;
  float spread = max(min(size.x, size.y) * uTouchK.y, 1.0);
  float lit = touch.z * exp(-dot(tp, tp) / (2.0 * spread * spread));
  c += uTouchK.x * lit;
  c += uTouchK.z * lit * rimT * (1.0 - 0.35 * dark);

  c = clamp(c, 0.0, 1.0);
  return half4(half3(c) * half(coverage), half(coverage));
}
"""

  /**
   * One shape. Coordinates are the inner RenderNode's: the glass occupies
   * [uOrigin, uOrigin + uSize] and the margin around it holds backdrop for the refraction to
   * sample from. uScheme = dark, adaptive; uFrost = light, dark.
   */
  const val SOURCE: String =
      COMMON +
          """
uniform float2 uSize;
uniform float2 uOrigin;
uniform float uRadius;
uniform float uZoom;
uniform float4 uTint;
uniform float2 uScheme;
uniform float2 uFrost;
uniform float3 uTouch;

half4 main(float2 coord) {
  float2 halfSize = uSize * 0.5;
  float2 corner = cornerShape(halfSize, min(uRadius, min(halfSize.x, halfSize.y)));
  float d = sdShape(coord - uOrigin - halfSize, halfSize, corner);
  if (d >= 0.5) {
    return half4(0.0);
  }
  return shade(coord, uOrigin, uSize, corner, d, uZoom, uScheme, uFrost, uTint, uTouch);
}
"""

  /**
   * Every live glass shape of a tile in one pass. Each pixel finds the topmost glass shape
   * covering it and shades it; everything else is transparent. Glass views then just show
   * their part of this layer, so N glass views cost one shader pass instead of N.
   *
   * Per shape: uRect = x, y, w, h (tile px); uShape = radius, zoom, dark, adaptive;
   * uFrost = light, dark, -, -; uTint = rgba; uTouch = x, y (shape-local px), strength, -.
   */
  const val SHEET_SOURCE: String =
      COMMON +
          """
uniform int uCount;
uniform float4 uRect[16];
uniform float4 uShape[16];
uniform float4 uFrost[16];
uniform float4 uTint[16];
uniform float4 uTouch[16];

half4 main(float2 coord) {
  int found = -1;
  float d = 0.0;
  float2 corner = float2(0.0);
  for (int i = 0; i < 16; i++) {
    if (i >= uCount) {
      break;
    }
    float4 rc = uRect[i];
    if (coord.x >= rc.x - 1.0 && coord.y >= rc.y - 1.0 && coord.x <= rc.x + rc.z + 1.0 && coord.y <= rc.y + rc.w + 1.0) {
      float2 hs = rc.zw * 0.5;
      float2 ci = cornerShape(hs, min(uShape[i].x, min(hs.x, hs.y)));
      float di = sdShape(coord - rc.xy - hs, hs, ci);
      if (di < 0.5) {
        found = i;
        d = di;
        corner = ci;
      }
    }
  }
  if (found < 0) {
    return half4(0.0);
  }
  // Uniform arrays can only be indexed by loop indices in AGSL, so fetch the winner's values
  // with a second (cheap) loop.
  float4 rect = float4(0.0);
  float4 shape = float4(0.0);
  float4 frost = float4(0.0);
  float4 tint = float4(0.0);
  float4 touch = float4(0.0);
  for (int i = 0; i < 16; i++) {
    if (i == found) {
      rect = uRect[i];
      shape = uShape[i];
      frost = uFrost[i];
      tint = uTint[i];
      touch = uTouch[i];
    }
  }
  return shade(coord, rect.xy, rect.zw, corner, d, shape.y, shape.zw, frost.xy, tint, touch.xyz);
}
"""
}
