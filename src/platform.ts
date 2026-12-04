import { Platform } from 'react-native'

const androidApi = Platform.OS === 'android' ? Number(Platform.Version) : 0
const iosMajor = Platform.OS === 'ios' ? parseInt(String(Platform.Version), 10) : 0

/**
 * What this device draws:
 * - 'system': Apple's own liquid glass (iOS 26+)
 * - 'material': a system material blur (iOS before 26)
 * - 'full': live backdrop, blur and the refracting glass shader (Android 13+)
 * - 'blur': live backdrop and blur, no refraction (Android 12)
 * - 'frosted': a translucent frosted fill (older Android)
 * - 'none': any other platform
 */
export const glassTier: 'system' | 'material' | 'full' | 'blur' | 'frosted' | 'none' =
  Platform.OS === 'ios'
    ? iosMajor >= 26
      ? 'system'
      : 'material'
    : Platform.OS === 'android'
      ? androidApi >= 33
        ? 'full'
        : androidApi >= 31
          ? 'blur'
          : 'frosted'
      : 'none'

/** True where <GlassView> renders glass (iOS and Android). */
export const isAvailable = Platform.OS === 'ios' || Platform.OS === 'android'

/** True where the glass is Apple's own liquid glass rather than this package's. */
export const hasNativeLiquidGlass = glassTier === 'system'
