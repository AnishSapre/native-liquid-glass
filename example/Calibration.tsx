import React, { useEffect } from 'react'
import { StyleSheet, Text, View } from 'react-native'
import { GlassView, getGlassTuning, setGlassTuning } from 'native-liquid-glass'

/**
 * The calibration canvas: the same fixed scenes, at the same size in dp, on iOS (Apple's
 * glass) and Android (this package's), so screenshots of the two can be compared pixel by
 * pixel. Keep this file in step with calibration/layout.json, which the scripts read.
 *
 * Magenta squares mark the canvas corners; the scripts find them to crop and scale each
 * screenshot to the canvas, whatever the device's size and density.
 */
export const CANVAS = { width: 360, height: 572 }
const MARK = 10
const CELL = { width: 170, height: 130 }
const GAP = 8
const PAD_X = 6
const PAD_Y = 14

// 'plain' shows the page colour (light or dark with the scheme): glass over a plain screen,
// like a tab bar, where only the rim and shadow make it visible.
export const SCENES = ['stripes', 'spectrum', 'checker', 'text', 'blobs', 'dark', 'plain', 'white'] as const

/**
 * Probe pages (liquidglass://calibrate?page=b..h, or capture.py --page): scenes that measure
 * one thing each, for reading the iOS glass off a screenshot. Ramps and triangle waves encode
 * position as brightness, so a shot through the glass shows where every pixel was sampled
 * from (the lens); flat greys and colours give the tone and colour response and, at the
 * edge, the rim light; step edges and single bars show how far the glass spreads light; fine
 * lines and dots show the blur and the fold at the rim.
 */
export const PAGES = {
  a: SCENES,
  b: ['rampX', 'rampY', 'fine', 'dots', '#000000', '#404040', '#808080', '#c0c0c0'],
  d: ['triX0', 'triX1', 'triY0', 'triY1', 'rampX', 'rampY', '#606060', '#a0a0a0'],
  // Other sizes (see SIZE_SHAPES), over slower triangles (period 48dp).
  e: ['wideX0', 'wideX1', 'wideX2', 'wideX3', 'wideY0', 'wideY1', 'wideY2', 'wideY3'],
  f: ['wideX0', 'wideX1', 'wideX2', 'wideX3', 'wideY0', 'wideY1', 'wideY2', 'wideY3'],
  g: ['wideX0', 'wideX1', 'wideX2', 'wideX3', 'wideY0', 'wideY1', 'wideY2', 'wideY3'],
  // Step edges and single bars: how far the glass spreads light (its blur kernels).
  h: ['edgeBW', 'edgeGrey', 'edgeWB', 'edgeH', 'barsW', 'barsB', 'edgeColor', 'duty'],
  c: ['#ff0000', '#00ff00', '#0000ff', '#ffff00', '#c08040', '#4080c0', '#80c040', '#c040a0'],
} as const
export type Page = keyof typeof PAGES
type Scene = (typeof PAGES)[Page][number]

function cellOrigin(i: number) {
  return { left: PAD_X + (i % 2) * (CELL.width + GAP), top: PAD_Y + Math.floor(i / 2) * (CELL.height + GAP) }
}

/**
 * A triangle wave of brightness (period 16dp, #404040..#c0c0c0), optionally shifted a quarter
 * period. Two of them in quadrature pin a position to a fraction of a dp; the ramps tell the
 * periods apart.
 */
function triangle(direction: 'right' | 'bottom', quarters: number, length: number, half = 8) {
  const grey = (t: number) => {
    const v = Math.round(64 + 128 * t)
    return `rgb(${v}, ${v}, ${v})`
  }
  const shift = (quarters * half) / 2
  // Brightness (0..1) at x: a triangle with its minimum at x = -shift.
  const at = (x: number) => {
    const u = (((x + shift) % (2 * half)) + 2 * half) % (2 * half)
    return u <= half ? u / half : 2 - u / half
  }
  const stops = [`${grey(at(0))} 0px`]
  for (let k = 1; k * half - shift <= length + half; k++) {
    const x = k * half - shift
    if (x > 0) stops.push(`${grey(at(x))} ${x}px`)
  }
  return `linear-gradient(to ${direction}, ${stops.join(', ')})`
}

const hsl = (h: number, s = 85, l = 55) => `hsl(${h}, ${s}%, ${l}%)`

/**
 * n vertical bands across the cell. Absolutely placed and overlapping by 1dp: flex children
 * get fractional widths and leave hairline seams that each platform rounds differently.
 */
function Bands({ n, color, children }: { n: number; color: (i: number) => string; children?: (i: number) => React.ReactNode }) {
  const w = CELL.width / n
  return (
    <>
      {Array.from({ length: n }, (_, i) => (
        <View key={i} style={[styles.band, { left: i * w, width: w + 1, backgroundColor: color(i) }]}>
          {children?.(i)}
        </View>
      ))}
    </>
  )
}

function Backdrop({ scene }: { scene: Scene }) {
  switch (scene) {
    case 'stripes':
      return <Bands n={12} color={i => (i % 2 ? '#111' : '#fff')} />
    case 'spectrum':
      return <Bands n={24} color={i => hsl(i * 15)} />
    case 'checker':
      // Navy cells over a yellow ground, so any seam is the same yellow.
      return (
        <View style={[styles.fill, { backgroundColor: '#fde047' }]}>
          {Array.from({ length: 48 }, (_, k) => {
            const r = Math.floor(k / 8)
            const c = k % 8
            if ((r + c) % 2 === 0) return null
            const w = CELL.width / 8
            const h = CELL.height / 6
            return <View key={k} style={[styles.abs, { left: c * w, top: r * h, width: w + 0.5, height: h + 0.5, backgroundColor: '#1e3a8a' }]} />
          })}
        </View>
      )
    case 'text':
      return (
        <View style={[styles.fill, { backgroundColor: '#fff', padding: 6 }]}>
          <Text style={styles.text}>
            Liquid glass bends the light at its rim and lifts the colour of what lies behind it. The
            quick brown fox jumps over the lazy dog 0123456789.
          </Text>
        </View>
      )
    case 'blobs':
      return (
        <View style={[styles.fill, { backgroundColor: '#f5e6d3' }]}>
          {[
            { x: -20, y: -30, d: 110, c: '#ff6b6b' },
            { x: 70, y: 10, d: 90, c: '#4d96ff' },
            { x: 110, y: 60, d: 100, c: '#6bcb77' },
            { x: 10, y: 70, d: 80, c: '#9b5de5' },
          ].map((b, i) => (
            <View
              key={i}
              style={{ position: 'absolute', left: b.x, top: b.y, width: b.d, height: b.d, borderRadius: b.d / 2, backgroundColor: b.c }}
            />
          ))}
        </View>
      )
    case 'plain':
      return null
    case 'rampX':
      return <View style={[styles.fill, { experimental_backgroundImage: 'linear-gradient(to right, #202020, #e0e0e0)' }]} />
    case 'rampY':
      return <View style={[styles.fill, { experimental_backgroundImage: 'linear-gradient(to bottom, #202020, #e0e0e0)' }]} />
    case 'triX0':
    case 'triX1':
      return <View style={[styles.fill, { experimental_backgroundImage: triangle('right', scene === 'triX1' ? 1 : 0, CELL.width) }]} />
    case 'triY0':
    case 'triY1':
      return <View style={[styles.fill, { experimental_backgroundImage: triangle('bottom', scene === 'triY1' ? 1 : 0, CELL.height) }]} />
    case 'wideX0':
    case 'wideX1':
    case 'wideX2':
    case 'wideX3':
      return <View style={[styles.fill, { experimental_backgroundImage: triangle('right', Number(scene[5]), CELL.width, 24) }]} />
    case 'wideY0':
    case 'wideY1':
    case 'wideY2':
    case 'wideY3':
      return <View style={[styles.fill, { experimental_backgroundImage: triangle('bottom', Number(scene[5]), CELL.height, 24) }]} />
    case 'edgeBW':
    case 'edgeGrey':
    case 'edgeWB':
    case 'edgeColor': {
      const [a, b] = { edgeBW: ['#000', '#fff'], edgeGrey: ['#404040', '#c0c0c0'], edgeWB: ['#fff', '#000'], edgeColor: ['#1e3a8a', '#fde047'] }[scene]
      return (
        <View style={[styles.fill, { backgroundColor: a }]}>
          <View style={[styles.abs, { left: 85, top: 0, width: 86, height: CELL.height, backgroundColor: b }]} />
        </View>
      )
    }
    case 'edgeH':
      return (
        <View style={[styles.fill, { backgroundColor: '#000' }]}>
          <View style={[styles.abs, { left: 0, top: 34, width: CELL.width, height: 60, backgroundColor: '#fff' }]} />
        </View>
      )
    case 'barsW':
    case 'barsB':
      return (
        <View style={[styles.fill, { backgroundColor: scene === 'barsW' ? '#000' : '#fff' }]}>
          {[36, 85, 125].map(x => (
            <View key={x} style={[styles.abs, { left: x - 2, top: 0, width: 4, height: CELL.height, backgroundColor: scene === 'barsW' ? '#fff' : '#000' }]} />
          ))}
        </View>
      )
    case 'duty':
      // A quarter white: 3.5dp white bars every 14dp.
      return (
        <View style={[styles.fill, { backgroundColor: '#000' }]}>
          {Array.from({ length: 13 }, (_, i) => (
            <View key={i} style={[styles.abs, { left: i * 14, top: 0, width: 3.5, height: CELL.height, backgroundColor: '#fff' }]} />
          ))}
        </View>
      )
    case 'fine':
      // 1.5dp black lines every 5dp, vertical on the left half and horizontal on the right.
      return (
        <View style={[styles.fill, { backgroundColor: '#fff' }]}>
          {Array.from({ length: 17 }, (_, i) => (
            <View key={'v' + i} style={[styles.abs, { left: i * 5 + 1, top: 0, width: 1.5, height: CELL.height, backgroundColor: '#000' }]} />
          ))}
          {Array.from({ length: 26 }, (_, i) => (
            <View key={'h' + i} style={[styles.abs, { left: 85, top: i * 5 + 1, width: 85, height: 1.5, backgroundColor: '#000' }]} />
          ))}
        </View>
      )
    case 'dots':
      // 3dp white dots on a 7dp grid over black.
      return (
        <View style={[styles.fill, { backgroundColor: '#000' }]}>
          {Array.from({ length: 24 * 18 }, (_, k) => (
            <View
              key={k}
              style={[styles.abs, { left: (k % 24) * 7 + 2, top: Math.floor(k / 24) * 7 + 2, width: 3, height: 3, borderRadius: 1.5, backgroundColor: '#fff' }]}
            />
          ))}
        </View>
      )
    case 'white':
      return <View style={[styles.fill, { backgroundColor: '#fff' }]} />
    case 'dark':
      return (
        <Bands n={16} color={i => `rgb(${i * 4}, ${i * 4}, ${i * 5})`}>
          {i => (i % 3 === 0 ? <View style={styles.dot} /> : null)}
        </Bands>
      )
    default:
      return <View style={[styles.fill, { backgroundColor: scene }]} />
  }
}

/** The glass shapes every cell carries, in cell coordinates (calibration/layout.json). */
function Shapes({ scheme }: { scheme: 'light' | 'dark' }) {
  return (
    <>
      <GlassView colorScheme={scheme} style={[styles.abs, { left: 12, top: 12, width: 146, height: 44 }]} />
      <GlassView colorScheme={scheme} style={[styles.abs, { left: 12, top: 70, width: 48, height: 48 }]} />
      <GlassView colorScheme={scheme} cornerRadius={14} style={[styles.abs, { left: 72, top: 70, width: 86, height: 48 }]} />
    </>
  )
}

/** Pages e, f, g: other sizes. e: a thin and a thick capsule; f: a large card; g: the usual three. */
function SizeShapes({ scheme, page }: { scheme: 'light' | 'dark'; page: Page }) {
  if (page === 'e') {
    return (
      <>
        <GlassView colorScheme={scheme} style={[styles.abs, { left: 10, top: 8, width: 150, height: 28 }]} />
        <GlassView colorScheme={scheme} style={[styles.abs, { left: 10, top: 48, width: 150, height: 72 }]} />
      </>
    )
  }
  return <GlassView colorScheme={scheme} cornerRadius={28} style={[styles.abs, { left: 10, top: 10, width: 150, height: 110 }]} />
}

export function CalibrationScreen({ dark, page = 'a', glass = true }: { dark: boolean; page?: Page; glass?: boolean }) {
  // A still light, so screenshots are repeatable; restored on the way out.
  useEffect(() => {
    const before = getGlassTuning()?.motionLight
    setGlassTuning({ motionLight: 0 })
    return () => {
      if (before !== undefined) setGlassTuning({ motionLight: before })
    }
  }, [])

  const scheme = dark ? 'dark' : 'light'
  return (
    <View style={styles.screen}>
      <View style={[styles.canvas, { backgroundColor: dark ? '#000' : '#f2f2f7' }]} collapsable={false}>
        {[
          { left: 0, top: 0 },
          { left: CANVAS.width - MARK, top: 0 },
          { left: 0, top: CANVAS.height - MARK },
          { left: CANVAS.width - MARK, top: CANVAS.height - MARK },
        ].map((p, i) => (
          <View key={i} style={[styles.mark, p]} />
        ))}
        {PAGES[page].map((scene, i) => (
          <View key={scene} style={[styles.cell, cellOrigin(i)]}>
            <Backdrop scene={scene} />
            {!glass ? null : page === 'e' || page === 'f' ? <SizeShapes scheme={scheme} page={page} /> : <Shapes scheme={scheme} />}
          </View>
        ))}
      </View>
    </View>
  )
}

const styles = StyleSheet.create({
  screen: { flex: 1, alignItems: 'center', justifyContent: 'center' },
  canvas: { width: CANVAS.width, height: CANVAS.height },
  mark: { position: 'absolute', width: MARK, height: MARK, backgroundColor: '#ff00ff' },
  cell: { position: 'absolute', width: CELL.width, height: CELL.height, overflow: 'hidden' },
  band: { position: 'absolute', top: 0, bottom: 0 },
  fill: { flex: 1 },
  abs: { position: 'absolute' },
  text: { fontSize: 13, lineHeight: 17, color: '#111' },
  dot: { width: 6, height: 6, borderRadius: 3, backgroundColor: '#fff', marginTop: 20, marginLeft: 2 },
})
