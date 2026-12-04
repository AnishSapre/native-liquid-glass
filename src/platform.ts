import { Platform } from 'react-native'

const androidApi = Platform.OS === 'android' ? Number(Platform.Version) : 0

/**
 * What this device draws:
 * - 'full': live backdrop, blur and the refracting glass shader (Android 13+)
 * - 'blur': live backdrop and blur, no refraction (Android 12)
 * - 'frosted': a translucent frosted fill (older Android)
 * - 'none': not Android (iOS uses Apple's own glass in the component packages)
 */
export const glassTier: 'full' | 'blur' | 'frosted' | 'none' =
  Platform.OS !== 'android' ? 'none' : androidApi >= 33 ? 'full' : androidApi >= 31 ? 'blur' : 'frosted'

/** True on Android, where this package draws the glass. */
export const isAvailable = Platform.OS === 'android'
