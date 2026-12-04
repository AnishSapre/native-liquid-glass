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
export const CANVAS = { width: 360, height: 434 }
const MARK = 10
const CELL = { width: 170, height: 130 }
const GAP = 8
const PAD_X = 6
const PAD_Y = 14

export const SCENES = ['stripes', 'spectrum', 'checker', 'text', 'blobs', 'dark'] as const
type Scene = (typeof SCENES)[number]

function cellOrigin(i: number) {
  return { left: PAD_X + (i % 2) * (CELL.width + GAP), top: PAD_Y + Math.floor(i / 2) * (CELL.height + GAP) }
}

const hsl = (h: number, s = 85, l = 55) => `hsl(${h}, ${s}%, ${l}%)`

function Backdrop({ scene }: { scene: Scene }) {
  switch (scene) {
    case 'stripes':
      return (
        <View style={styles.row}>
          {Array.from({ length: 12 }, (_, i) => (
            <View key={i} style={[styles.fill, { backgroundColor: i % 2 ? '#111' : '#fff' }]} />
          ))}
        </View>
      )
    case 'spectrum':
      return (
        <View style={styles.row}>
          {Array.from({ length: 24 }, (_, i) => (
            <View key={i} style={[styles.fill, { backgroundColor: hsl(i * 15) }]} />
          ))}
        </View>
      )
    case 'checker':
      return (
        <View style={styles.fill}>
          {Array.from({ length: 6 }, (_, r) => (
            <View key={r} style={styles.row}>
              {Array.from({ length: 8 }, (_, c) => (
                <View key={c} style={[styles.fill, { backgroundColor: (r + c) % 2 ? '#1e3a8a' : '#fde047' }]} />
              ))}
            </View>
          ))}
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
    case 'dark':
      return (
        <View style={styles.row}>
          {Array.from({ length: 16 }, (_, i) => (
            <View key={i} style={[styles.fill, { backgroundColor: `rgb(${i * 4}, ${i * 4}, ${i * 5})` }]}>
              {i % 3 === 0 ? <View style={styles.dot} /> : null}
            </View>
          ))}
        </View>
      )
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

export function CalibrationScreen({ dark }: { dark: boolean }) {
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
        {SCENES.map((scene, i) => (
          <View key={scene} style={[styles.cell, cellOrigin(i)]}>
            <Backdrop scene={scene} />
            <Shapes scheme={scheme} />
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
  row: { flex: 1, flexDirection: 'row' },
  fill: { flex: 1 },
  abs: { position: 'absolute' },
  text: { fontSize: 13, lineHeight: 17, color: '#111' },
  dot: { width: 6, height: 6, borderRadius: 3, backgroundColor: '#fff', marginTop: 20, marginLeft: 2 },
})
