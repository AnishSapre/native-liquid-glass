package com.nativeliquidglass

/**
 * The liquid glass material, as an AGSL shader (Android 13+). It runs as a RenderEffect over
 * the (already blurred) backdrop and does what iOS 26 glass does optically:
 *
 *  - refraction: near the rim the surface curves like a convex lens, so the backdrop is
 *    sampled further inward and bends around the edge
 *  - chromatic dispersion: red and blue refract slightly differently at the rim
 *  - zoom: the whole lens magnifies (used while pressed / dragged)
 *  - frost and tint: a light haze (dark haze in dark mode) and an optional colour fill
 *  - specular rim: a thin bright edge line that faces a fixed light from the top left (a
 *    dimmer one on the opposite side), with a faint glow over the curved bevel
 *  - touch light: a soft glow under the finger while pressed
 *
 * Coordinates are the inner RenderNode's: the glass occupies [uOrigin, uOrigin + uSize] and
 * the margin around it holds backdrop for the refraction to sample from.
 */
internal object GlassShader {
  const val SOURCE: String =
      """
uniform shader content;
uniform float2 uSize;
uniform float2 uOrigin;
uniform float uRadius;
uniform float uRefraction;
uniform float uBevel;
uniform float uChroma;
uniform float uZoom;
uniform float4 uTint;
uniform float uFrost;
uniform float uDark;
uniform float uHighlight;
uniform float uRimWidth;
uniform float uAmbient;
uniform float2 uLight;
uniform float3 uTouch;

float sdRoundRect(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + float2(r);
  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
  float2 halfSize = uSize * 0.5;
  float2 local = coord - uOrigin;
  float2 p = local - halfSize;
  float r = min(uRadius, min(halfSize.x, halfSize.y));
  float d = sdRoundRect(p, halfSize, r);
  float coverage = clamp(0.5 - d, 0.0, 1.0);
  if (coverage <= 0.0) {
    return half4(0.0);
  }

  // Outward surface normal, from the distance field's gradient.
  float e = 0.75;
  float2 n = float2(
      sdRoundRect(p + float2(e, 0.0), halfSize, r) - sdRoundRect(p - float2(e, 0.0), halfSize, r),
      sdRoundRect(p + float2(0.0, e), halfSize, r) - sdRoundRect(p - float2(0.0, e), halfSize, r));
  float nl = length(n);
  n = nl > 0.0001 ? n / nl : float2(0.0);

  // 0 on the flat top of the glass, 1 at the rim; a circular bevel profile is steep at the edge.
  // The bend is a band at the edge; the middle shows what's behind undistorted (like
  // iOS). It scales down for small controls.
  float minHalf = min(halfSize.x, halfSize.y);
  float bevel = max(min(uBevel, minHalf * 0.6), 1.0);
  float refraction = min(uRefraction, minHalf * 0.45);
  float t = clamp(1.0 + d / bevel, 0.0, 1.0);
  float profile = 1.0 - sqrt(max(1.0 - t * t, 0.0));

  float2 center = uOrigin + halfSize;
  float2 base = center + (coord - center) / uZoom;
  float2 disp = -n * refraction * profile;
  float2 dc = disp * uChroma;

  half4 g = content.eval(base + disp);
  float3 c = float3(content.eval(base + disp + dc).r, g.g, content.eval(base + disp - dc).b);
  // Backdrop may be translucent (a transparent window): settle it on a neutral base.
  c += (1.0 - float(g.a)) * mix(float3(0.96), float3(0.11), uDark);

  // iOS glass picks up the colour of its surroundings, lifts the darks and makes colour
  // more vivid, with only a hint of frost.
  // One colour per shape (constant across it, so no streaks): a 4 x 3 grid over the shape
  // and a little around it.
  float3 amb = float3(0.0);
  float2 aLo = uOrigin - float2(uAmbient);
  float2 aSpan = uSize + float2(2.0 * uAmbient);
  for (int ix = 0; ix < 4; ix++) {
    for (int iy = 0; iy < 3; iy++) {
      amb += float3(content.eval(aLo + aSpan * float2((float(ix) + 0.5) / 4.0, (float(iy) + 0.5) / 3.0)).rgb);
    }
  }
  amb /= 12.0;
  c = mix(c, amb, 0.5);
  c = mix(c * 0.78 + 0.22, c * 0.85, uDark);
  float luma = dot(c, float3(0.2126, 0.7152, 0.0722));
  c = mix(float3(luma), c, 1.5);
  c = mix(c, mix(float3(1.0), float3(0.0), uDark), uFrost);
  c = mix(c, uTint.rgb, uTint.a);
  // A thin darker line right at the edge, where the glass refracts the most.
  c *= 1.0 - 0.22 * smoothstep(-uRimWidth * 0.45, 0.0, d);

  float facing = dot(n, uLight);
  float spec = pow(max(facing, 0.0), 1.5) + 0.55 * pow(max(-facing, 0.0), 1.5);
  // A thin specular line right at the edge (like iOS), plus a faint glow over the bevel.
  float rimT = clamp(1.0 + (d + uRimWidth * 0.45) / uRimWidth, 0.0, 1.0) * (1.0 - smoothstep(-uRimWidth * 0.45, 0.0, d));
  float glow = uHighlight * (rimT * rimT * (0.3 + 0.7 * spec) * 0.6 + pow(t, 4.0) * spec * 0.1);
  c += glow * (1.0 - 0.35 * uDark);

  float2 tp = local - uTouch.xy;
  float spread = min(uSize.x, uSize.y) * 0.65;
  c += uTouch.z * 0.16 * exp(-dot(tp, tp) / (2.0 * spread * spread));

  c = clamp(c, 0.0, 1.0);
  return half4(half3(c) * half(coverage), half(coverage));
}
"""
  /** Most glass shapes one sheet pass draws; more fall back to a layer each. */
  const val SHEET_MAX = 16

  /**
   * Every live glass shape on screen in one pass. Same optics as [SOURCE], but over the
   * whole window: each pixel finds the topmost glass shape covering it and shades it, and
   * everything else is transparent. Glass views then just show their part of this layer, so
   * N glass views cost one shader pass instead of N.
   *
   * Per shape: uRect = x, y, w, h (sheet px); uShape = radius, zoom, frost, dark;
   * uTint = rgba; uTouch = x, y (shape-local px), strength, highlight.
   */
  const val SHEET_SOURCE: String =
      """
uniform shader content;
uniform int uCount;
uniform float4 uRect[16];
uniform float4 uShape[16];
uniform float4 uTint[16];
uniform float4 uTouch[16];
uniform float uRefraction;
uniform float uBevel;
uniform float uChroma;
uniform float uRimWidth;
uniform float uAmbient;
uniform float2 uLight;

float sdRoundRect(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + float2(r);
  return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
  bool found = false;
  float4 rect = float4(0.0);
  float4 shape = float4(0.0);
  float4 tint = float4(0.0);
  float4 touch = float4(0.0);
  float d = 0.0;
  for (int i = 0; i < 16; i++) {
    if (i >= uCount) {
      break;
    }
    float4 rc = uRect[i];
    if (coord.x >= rc.x - 1.0 && coord.y >= rc.y - 1.0 && coord.x <= rc.x + rc.z + 1.0 && coord.y <= rc.y + rc.w + 1.0) {
      float2 hs = rc.zw * 0.5;
      float rr = min(uShape[i].x, min(hs.x, hs.y));
      float di = sdRoundRect(coord - rc.xy - hs, hs, rr);
      if (di < 0.5) {
        found = true;
        rect = rc;
        shape = uShape[i];
        tint = uTint[i];
        touch = uTouch[i];
        d = di;
      }
    }
  }
  if (!found) {
    return half4(0.0);
  }

  float2 size = rect.zw;
  float2 halfSize = size * 0.5;
  float2 local = coord - rect.xy;
  float2 p = local - halfSize;
  float r = min(shape.x, min(halfSize.x, halfSize.y));
  float coverage = clamp(0.5 - d, 0.0, 1.0);
  float zoom = shape.y;
  float frost = shape.z;
  float dark = shape.w;

  float e = 0.75;
  float2 n = float2(
      sdRoundRect(p + float2(e, 0.0), halfSize, r) - sdRoundRect(p - float2(e, 0.0), halfSize, r),
      sdRoundRect(p + float2(0.0, e), halfSize, r) - sdRoundRect(p - float2(0.0, e), halfSize, r));
  float nl = length(n);
  n = nl > 0.0001 ? n / nl : float2(0.0);

  // The bend is a band at the edge; the middle shows what's behind undistorted (like
  // iOS). It scales down for small controls.
  float minHalf = min(halfSize.x, halfSize.y);
  float bevel = max(min(uBevel, minHalf * 0.6), 1.0);
  float refraction = min(uRefraction, minHalf * 0.45);
  float t = clamp(1.0 + d / bevel, 0.0, 1.0);
  float profile = 1.0 - sqrt(max(1.0 - t * t, 0.0));

  float2 center = rect.xy + halfSize;
  float2 base = center + (coord - center) / zoom;
  float2 disp = -n * refraction * profile;
  float2 dc = disp * uChroma;

  half4 g = content.eval(base + disp);
  float3 c = float3(content.eval(base + disp + dc).r, g.g, content.eval(base + disp - dc).b);
  c += (1.0 - float(g.a)) * mix(float3(0.96), float3(0.11), dark);

  // iOS glass picks up the colour of its surroundings, lifts the darks and makes colour
  // more vivid, with only a hint of frost.
  // One colour per shape (constant across it, so no streaks): a 4 x 3 grid over the shape
  // and a little around it.
  float3 amb = float3(0.0);
  float2 aLo = rect.xy - float2(uAmbient);
  float2 aSpan = rect.zw + float2(2.0 * uAmbient);
  for (int ix = 0; ix < 4; ix++) {
    for (int iy = 0; iy < 3; iy++) {
      amb += float3(content.eval(aLo + aSpan * float2((float(ix) + 0.5) / 4.0, (float(iy) + 0.5) / 3.0)).rgb);
    }
  }
  amb /= 12.0;
  c = mix(c, amb, 0.5);
  c = mix(c * 0.78 + 0.22, c * 0.85, dark);
  float luma = dot(c, float3(0.2126, 0.7152, 0.0722));
  c = mix(float3(luma), c, 1.5);
  c = mix(c, mix(float3(1.0), float3(0.0), dark), frost);
  c = mix(c, tint.rgb, tint.a);
  // A thin darker line right at the edge, where the glass refracts the most.
  c *= 1.0 - 0.22 * smoothstep(-uRimWidth * 0.45, 0.0, d);

  float facing = dot(n, uLight);
  float spec = pow(max(facing, 0.0), 1.5) + 0.55 * pow(max(-facing, 0.0), 1.5);
  // A thin specular line right at the edge (like iOS), plus a faint glow over the bevel.
  float rimT = clamp(1.0 + (d + uRimWidth * 0.45) / uRimWidth, 0.0, 1.0) * (1.0 - smoothstep(-uRimWidth * 0.45, 0.0, d));
  float glow = touch.w * (rimT * rimT * (0.3 + 0.7 * spec) * 0.6 + pow(t, 4.0) * spec * 0.1);
  c += glow * (1.0 - 0.35 * dark);

  float2 tp = local - touch.xy;
  float spread = min(size.x, size.y) * 0.65;
  c += touch.z * 0.16 * exp(-dot(tp, tp) / (2.0 * spread * spread));

  c = clamp(c, 0.0, 1.0);
  return half4(half3(c) * half(coverage), half(coverage));
}
"""
}
