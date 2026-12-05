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
 *    a dimmer one opposite, and a soft glow reaching into the glass
 *  - a hairline dark outline, strongest on the sides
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
   * uLook  = ambientMix (light), saturation, lift, edgeDarken
   * uLook2 = innerShadow, highlightLight, highlightDark, backLight
   * uTone  = gain, darkLift, darkGain, darkCurve
   * uTone2 = darkSaturation, ambientMix (dark), px per dp, glow
   * uAmb   = the ambient copies of the backdrop in the content: x, y of where they start,
   *          their scale against the sharp backdrop, and 1 when there are any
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
uniform float2 uLight;
uniform float4 uLook;
uniform float4 uLook2;
uniform float4 uShapeK;
uniform float4 uTouchK;
uniform float4 uLens;
uniform float4 uTone;
uniform float4 uTone2;
uniform float4 uAmb;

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

// The ambient light at p for the shape at [origin, origin + size]: the backdrop under the
// shape, widely blurred. A small copy of it sits below the backdrop in the content, at the
// shape's own position scaled down, so it is read with a bilinear filter by hand.
float3 ambientAt(float2 p, float2 origin, float2 size, float3 neutral) {
  float2 q = clamp((p - origin) * uAmb.z, float2(0.5), max(size * uAmb.z - float2(0.5), float2(0.5))) - float2(0.5);
  float2 i = floor(q);
  float2 f = q - i;
  float2 last = max(floor(size * uAmb.z) - float2(1.0), float2(0.0));
  float2 o = uAmb.xy + floor(origin * uAmb.z) + float2(0.5);
  float2 i0 = min(i, last);
  float2 i1 = min(i + float2(1.0), last);
  half4 a = content.eval(o + i0);
  half4 b = content.eval(o + float2(i1.x, i0.y));
  half4 c = content.eval(o + float2(i0.x, i1.y));
  half4 d = content.eval(o + i1);
  float4 m = mix(mix(float4(a), float4(b), f.x), mix(float4(c), float4(d), f.x), f.y);
  return m.rgb + (1.0 - m.a) * neutral;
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

  // Light or dark glass: the colour scheme, or (adaptive) the brightness of what's behind.
  float3 neutralScheme = mix(float3(0.96), float3(0.11), scheme.x);
  float dark = scheme.x;
  if (scheme.y > 0.0) {
    float3 mid = uAmb.w > 0.5 ? ambientAt(center, origin, size, neutralScheme) : float3(content.eval(center).rgb);
    dark = mix(scheme.x, 1.0 - smoothstep(uShapeK.z, uShapeK.w, dot(mid, LUMA)), scheme.y);
  }
  float3 neutral = mix(float3(0.96), float3(0.11), dark);

  // The backdrop, bent by the lens. Sharp in the middle like iOS; an optional blur grows
  // across the edge band, and an optional red / blue split.
  half4 g = content.eval(base + disp);
  float br = uLens.w * t * t;
  float3 c;
  if (br < 0.5 && uChroma == 0.0) {
    c = float3(g.rgb);
  } else {
    c = float3(soft(base + disp + dc, br).r, soft(base + disp, br).g, soft(base + disp - dc, br).b);
  }
  c += (1.0 - float(g.a)) * neutral;

  // iOS glass spreads the light around it: the backdrop under a very wide blur is mixed in,
  // per channel, but only where it brightens light glass (or darkens dark glass). So dark
  // content near bright content lifts and washes out, and bright content stays crisp.
  // It is the light under this shape only, read where the lens looks.
  float3 amb = uAmb.w > 0.5 ? ambientAt(base + disp, origin, size, neutral) : c;
  float3 xl = c + uLook.x * max(amb - c, float3(0.0));
  float3 xd = c - uTone2.y * max(c - amb, float3(0.0));
  // Light glass: more vivid, then lifted towards white. Dark glass: a curve that lifts the
  // blacks a little and holds the whites down.
  float ll = dot(xl, LUMA);
  float3 cl = float3(uLook.z) + uTone.x * (float3(ll) + uLook.y * (xl - float3(ll)));
  float ld = dot(xd, LUMA);
  float3 cd = float3(uTone.y + uTone.z * (1.0 - pow(1.0 - clamp(ld, 0.0, 1.0), uTone.w))) + uTone2.x * (xd - float3(ld));
  c = mix(cl, cd, dark);
  c = mix(c, mix(float3(1.0), float3(0.0), dark), mix(frost.x, frost.y, dark));
  c = mix(c, tint.rgb, tint.a);

  // The rim, as measured on iOS. depth = dp in from the edge; facing = 1 where the edge
  // faces the light, -1 opposite, 0 on the sides.
  float facing = dot(n, uLight);
  float up = max(facing, 0.0);
  float down = max(-facing, 0.0);
  float dp = uTone2.z;
  float depth = max(-d, 0.0) / dp;
  // A bright line hugging the edge: strongest facing the light, weaker opposite, faint on the
  // sides (dark glass: none there). Then a soft glow that reaches a few dp into the glass,
  // and on light glass a faint wider one all round that only shows over dark content.
  float bright = clamp(dot(c, LUMA), 0.0, 1.0);
  float lineL = 0.11 + 0.24 * pow(up, 6.0) + 0.24 * uLook2.w * pow(down, 6.0);
  float lineD = 0.22 * pow(abs(facing), 2.5);
  float glowL = 0.10 * (1.0 - bright) * (1.0 - bright) * exp(-depth / 10.0) + 0.08 * up * up * exp(-depth / 4.0) + 0.04 * pow(down, 4.0) * exp(-depth / 2.3);
  float glowD = 0.05 * pow(abs(facing), 6.0) * exp(-depth / 3.0);
  float rimT = pow(max(1.0 - max(-d, 0.0) / uRimWidth, 0.0), 1.5);
  float highlight = mix(uLook2.y, uLook2.z, dark);
  float shine = highlight * mix(lineL, lineD, dark) * rimT + uTone2.w * mix(glowL, glowD, dark);
  // It adds less over a bright backdrop.
  c += shine * (1.3 - 0.8 * bright);
  // The inner shadow of thicker glass, on the side away from the light (off by default).
  c *= 1.0 - uLook2.x * t * t * down;
  // Dark glass is a touch darker towards its sides and its lit edge.
  c *= 1.0 - dark * (0.045 * (1.0 - facing * facing) + 0.02 * up) * exp(-depth / 12.0);
  // A hairline dark outline around the glass, sitting on its edge and just outside it,
  // strongest on the sides where no highlight covers it.
  float ring = uLook.w * (0.12 + 0.88 * (1.0 - facing * facing)) * max(1.0 - abs(d / dp - 0.17) / 0.4, 0.0);
  c *= 1.0 - ring;

  // Touch light: a soft glow spreading from the finger, and the rim lighting up near it.
  float2 tp = local - touch.xy;
  float spread = max(min(size.x, size.y) * uTouchK.y, 1.0);
  float lit = touch.z * exp(-dot(tp, tp) / (2.0 * spread * spread));
  c += uTouchK.x * lit;
  c += uTouchK.z * lit * rimT * (1.0 - 0.35 * dark);

  c = clamp(c, 0.0, 1.0);
  return half4(half3(c) * half(coverage), half(coverage + (1.0 - coverage) * ring));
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
  if (d >= 0.5 + uTone2.z * 0.6) {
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
    float o = 1.0 + uTone2.z * 0.6;
    if (coord.x >= rc.x - o && coord.y >= rc.y - o && coord.x <= rc.x + rc.z + o && coord.y <= rc.y + rc.w + o) {
      float2 hs = rc.zw * 0.5;
      float2 ci = cornerShape(hs, min(uShape[i].x, min(hs.x, hs.y)));
      float di = sdShape(coord - rc.xy - hs, hs, ci);
      if (di < 0.5 + uTone2.z * 0.6) {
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
