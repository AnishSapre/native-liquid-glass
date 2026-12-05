import React, { useEffect, useState } from 'react'
import { Linking, ScrollView, StatusBar, StyleSheet, Text, View } from 'react-native'
import { SafeAreaProvider, useSafeAreaInsets } from 'react-native-safe-area-context'
import { GlassButton } from 'native-glass-button'
import { GlassView, getGlassQuality, glassTier, setGlassQuality, setGlassTuning, type GlassQuality } from 'native-liquid-glass'
import { Slider } from 'native-slider'
import { SegmentedControl } from 'native-segmented-control'
import { TabBar, useNativeTabBarHeight } from 'native-tab-bar'
import { CalibrationScreen, PAGES, type Page } from './Calibration'

const COLORS = ['#FF6B6B', '#FFD93D', '#6BCB77', '#4D96FF', '#9B5DE5', '#F15BB5', '#00BBF9', '#FEE440']

/** Busy, high-contrast content, so the blur and refraction are easy to see. */
function Backdrop({ dark }: { dark: boolean }) {
  return (
    <>
      {Array.from({ length: 24 }, (_, i) => (
        <View key={i} style={[styles.card, { backgroundColor: COLORS[i % COLORS.length] }]}>
          <Text style={styles.cardTitle}>Liquid glass {i + 1}</Text>
          <View style={styles.stripes}>
            {Array.from({ length: 12 }, (_, j) => (
              <View key={j} style={[styles.stripe, { backgroundColor: j % 2 ? '#111' : '#fff' }]} />
            ))}
          </View>
          <Text style={[styles.body, { color: dark ? '#fff' : '#111' }]}>
            The quick brown fox jumps over the lazy dog. Scroll me under the glass.
          </Text>
        </View>
      ))}
    </>
  )
}

type ScreenProps = { dark: boolean; setDark: (update: (d: boolean) => boolean) => void }

function ButtonsScreen({ dark, setDark }: ScreenProps) {
  const insets = useSafeAreaInsets()
  // Keep the bottom controls clear of the floating tab bar.
  const tabBar = useNativeTabBarHeight() || insets.bottom + 70
  const [likes, setLikes] = useState(0)
  const [loading, setLoading] = useState(false)
  const [lastMenu, setLastMenu] = useState('none')
  const [quality, setQuality] = useState<GlassQuality>(() => getGlassQuality() ?? 'full')
  const scheme = dark ? 'dark' : 'light'

  return (
    <View style={styles.fill}>
      <ScrollView contentContainerStyle={{ paddingTop: insets.top + 80, paddingBottom: tabBar + 200 }}>
        <Backdrop dark={dark} />
      </ScrollView>

      {/* Top bar: icon buttons, like an iOS 26 navigation bar. */}
      <View style={[styles.topBar, { top: insets.top + 8 }]}>
        <GlassButton systemImage="chevron.left" colorScheme={scheme} style={styles.icon} onPress={() => setDark(d => !d)} />
        {/* Switches the Android glass between full and efficient (see setGlassQuality). */}
        <GlassButton
          title={quality === 'efficient' ? 'Efficient' : 'Full'}
          colorScheme={scheme}
          autoWidth
          style={styles.pill}
          onPress={() => {
            const next = quality === 'efficient' ? 'full' : 'efficient'
            setGlassQuality(next)
            setQuality(next)
          }}
        />
        <View style={styles.fill} />
        <GlassButton
          systemImage="heart.fill"
          tintColor="#FF2D55"
          colorScheme={scheme}
          style={styles.icon}
          onPress={() => setLikes(n => n + 1)}
        />
        <GlassButton
          systemImage="ellipsis"
          colorScheme={scheme}
          style={styles.icon}
          menuItems={[
            { id: 'share', title: 'Share', systemImage: 'square.and.arrow.up' },
            { id: 'dup', title: 'Duplicate', systemImage: 'doc.on.doc' },
            { id: 'fav', title: 'Favourite', systemImage: 'star' },
            { id: 'delete', title: 'Delete', systemImage: 'trash', destructive: true },
          ]}
          onMenuSelect={setLastMenu}
        />
      </View>

      {/* Comparison row over card 1's stripes (at scroll 0), for side-by-side iOS vs Android
          screenshots. Fixed-width and autoWidth versions of the same buttons. */}
      <View style={[styles.compareCard, { top: insets.top + 64 }]} pointerEvents="box-none">
        <Text style={styles.compareTitle}>Liquid glass</Text>
        <View style={styles.compareStripes}>
          {Array.from({ length: 12 }, (_, j) => (
            <View key={j} style={[styles.stripe, { backgroundColor: j % 2 ? '#111' : '#fff' }]} />
          ))}
        </View>
        <View style={styles.compareRow}>
          <GlassButton systemImage="xmark" colorScheme={scheme} style={styles.icon} />
          <GlassButton title="Fixed" colorScheme={scheme} style={[styles.pill, { width: 96 }]} />
          <GlassButton title="Auto" tintColor="#FF2D55" colorScheme={scheme} autoWidth style={styles.pill} />
          <GlassButton title="Go" variant="prominent" colorScheme={scheme} style={[styles.pill, { width: 72 }]} />
        </View>
      </View>

      {/* A glass panel with React Native content inside. */}
      <GlassView colorScheme={scheme} cornerRadius={28} interactive style={[styles.panel, { bottom: tabBar + 88 }]}>
        <Text style={[styles.panelText, { color: dark ? '#fff' : '#111' }]}>
          Tier: {glassTier} · {quality} · likes {likes} · menu: {lastMenu}
        </Text>
        <Text style={[styles.panelSub, { color: dark ? '#ccc' : '#444' }]}>Tap the back arrow to toggle dark mode</Text>
      </GlassView>

      {/* Bottom row: prominent, loading and disabled buttons. */}
      <View style={[styles.bottomBar, { bottom: tabBar + 16 }]}>
        <GlassButton
          title="Upload"
          systemImage="square.and.arrow.up"
          loading={loading}
          colorScheme={scheme}
          autoWidth
          style={styles.pill}
          onPress={() => {
            setLoading(true)
            setTimeout(() => setLoading(false), 2000)
          }}
        />
        <GlassButton title="Off" disabled colorScheme={scheme} autoWidth style={styles.pill} />
        <GlassButton title="Done" variant="prominent" colorScheme={scheme} autoWidth style={styles.pill} onPress={() => {}} />
      </View>
    </View>
  )
}

/** A fixed card, so both platforms render the same content behind a control. */
function TestCard({ color, children }: { color: string; children: React.ReactNode }) {
  return (
    <View style={[styles.testCard, { backgroundColor: color }]}>
      <Text style={styles.compareTitle}>Liquid glass</Text>
      <View style={styles.compareStripes}>
        {Array.from({ length: 12 }, (_, j) => (
          <View key={j} style={[styles.stripe, { backgroundColor: j % 2 ? '#111' : '#fff' }]} />
        ))}
      </View>
      <View style={styles.testControl}>{children}</View>
    </View>
  )
}

function ControlsScreen({ dark }: ScreenProps) {
  const insets = useSafeAreaInsets()
  const tabBar = useNativeTabBarHeight() || insets.bottom + 70
  const scheme = dark ? 'dark' : 'light'
  const [volume, setVolume] = useState(0.4)
  const [brightness, setBrightness] = useState(0.7)
  const [period, setPeriod] = useState(1)
  const [mode, setMode] = useState(0)
  return (
    <ScrollView contentContainerStyle={{ paddingTop: insets.top + 16, paddingBottom: tabBar + 24 }}>
      <TestCard color="#F8D95F">
        <Slider value={volume} onValueChange={setVolume} />
      </TestCard>
      <TestCard color="#FF6B6B">
        <Slider value={brightness} onValueChange={setBrightness} minimumTrackTintColor="#111" />
      </TestCard>
      <TestCard color="#6BCB77">
        <SegmentedControl values={['Day', 'Week', 'Month']} selectedIndex={period} onChange={setPeriod} colorScheme={scheme} />
      </TestCard>
      <TestCard color="#4D96FF">
        <SegmentedControl values={['List', 'Grid']} selectedIndex={mode} onChange={setMode} colorScheme={scheme} />
      </TestCard>
      <Text style={[styles.readout, { color: dark ? '#fff' : '#111' }]}>
        volume {volume.toFixed(2)} · brightness {brightness.toFixed(2)} · period {period} · mode {mode}
      </Text>
      <Backdrop dark={dark} />
    </ScrollView>
  )
}

const TABS = [
  { key: 'buttons', title: 'Buttons', systemImage: 'house', selectedSystemImage: 'house.fill' },
  { key: 'controls', title: 'Controls', systemImage: 'slider.horizontal.3' },
  { key: 'calibrate', title: 'Calibrate', systemImage: 'gearshape', selectedSystemImage: 'gearshape.fill' },
]

/**
 * liquidglass://calibrate?dark=0|1&tuning=<url-encoded JSON> opens the calibration canvas and
 * applies glass tuning (Android). calibration/fit.py drives the app this way.
 */
function useCalibrationLinks(open: (dark: boolean | null, page: Page, glass: boolean) => void) {
  useEffect(() => {
    const handle = (url: string | null | undefined) => {
      if (!url || !url.startsWith('liquidglass://calibrate')) return
      const query = url.split('?')[1] ?? ''
      const params: Record<string, string> = {}
      for (const part of query.split('&')) {
        const [k, v] = part.split('=')
        if (k) params[k] = decodeURIComponent(v ?? '')
      }
      if (params.tuning) {
        try {
          setGlassTuning(JSON.parse(params.tuning))
        } catch {
          console.warn('calibrate: bad tuning JSON')
        }
      }
      const page = params.page && params.page in PAGES ? (params.page as Page) : 'a'
      open(params.dark === undefined ? null : params.dark === '1', page, params.glass !== '0')
    }
    Linking.getInitialURL().then(handle)
    const sub = Linking.addEventListener('url', e => handle(e.url))
    return () => sub.remove()
  }, [open])
}

/** A tab's screen: built on the first visit, then kept and hidden while another is showing. */
function Tab({ active, children }: { active: boolean; children: React.ReactNode }) {
  const visited = React.useRef(active)
  if (active) visited.current = true
  if (!visited.current) return null
  return <View style={active ? styles.fill : styles.hidden}>{children}</View>
}

function Root() {
  const [dark, setDark] = useState(false)
  const [tab, setTab] = useState(0)
  const [page, setPage] = useState<Page>('a')
  const [glass, setGlass] = useState(true)
  const openCalibration = React.useCallback((d: boolean | null, p: Page, g: boolean) => {
    setTab(2)
    setPage(p)
    setGlass(g)
    if (d !== null) setDark(d)
  }, [])
  useCalibrationLinks(openCalibration)
  return (
    <View style={[styles.fill, { backgroundColor: dark ? '#000' : '#f2f2f7' }]}>
      <StatusBar barStyle={dark ? 'light-content' : 'dark-content'} />
      {/* Screens stay mounted once visited and are only hidden, like a navigator's tabs:
          rebuilding a screen of glass on every switch is what makes switching feel late. */}
      <Tab active={tab === 0}>
        <ButtonsScreen dark={dark} setDark={setDark} />
      </Tab>
      <Tab active={tab === 1}>
        <ControlsScreen dark={dark} setDark={setDark} />
      </Tab>
      <Tab active={tab === 2}>
        <CalibrationScreen dark={dark} page={page} glass={glass} />
      </Tab>
      <TabBar items={TABS} selectedIndex={tab} onSelect={setTab} colorScheme={dark ? 'dark' : 'light'} />
    </View>
  )
}

export default function App() {
  return (
    <SafeAreaProvider>
      <Root />
    </SafeAreaProvider>
  )
}

const styles = StyleSheet.create({
  fill: { flex: 1 },
  hidden: { display: 'none' },
  card: { marginHorizontal: 16, marginBottom: 14, borderRadius: 22, padding: 18, overflow: 'hidden' },
  cardTitle: { fontSize: 30, fontWeight: '800', color: '#111' },
  stripes: { flexDirection: 'row', height: 26, marginVertical: 10 },
  stripe: { flex: 1 },
  body: { fontSize: 16 },
  topBar: { position: 'absolute', left: 16, right: 16, flexDirection: 'row', alignItems: 'center', gap: 10 },
  icon: { width: 44, height: 44 },
  pill: { height: 44 },
  // A fixed backdrop, so both platforms render the same content behind the comparison row.
  compareCard: { position: 'absolute', left: 16, right: 16, height: 130, borderRadius: 22, backgroundColor: '#F8D95F', padding: 14 },
  compareTitle: { fontSize: 30, fontWeight: '800', color: '#111' },
  compareStripes: { flexDirection: 'row', height: 26, marginTop: 8 },
  compareRow: { position: 'absolute', left: 8, right: 8, top: 54, flexDirection: 'row', alignItems: 'center', gap: 10 },
  panel: { position: 'absolute', left: 16, right: 16, padding: 18 },
  panelText: { fontSize: 16, fontWeight: '600' },
  panelSub: { fontSize: 13, marginTop: 4 },
  testCard: { marginHorizontal: 16, marginBottom: 14, height: 150, borderRadius: 22, padding: 14 },
  testControl: { position: 'absolute', left: 14, right: 14, top: 62 },
  readout: { marginHorizontal: 16, marginBottom: 14, fontSize: 15 },
  bottomBar: { position: 'absolute', left: 16, right: 16, flexDirection: 'row', justifyContent: 'center', gap: 12 },
})
