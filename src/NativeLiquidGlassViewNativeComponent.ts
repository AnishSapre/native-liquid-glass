import { codegenNativeComponent, type CodegenTypes, type ColorValue, type ViewProps } from 'react-native'

export interface NativeProps extends ViewProps {
  /** Corner radius in dp. Leave unset (-1) for a capsule. */
  cornerRadius?: CodegenTypes.WithDefault<CodegenTypes.Double, -1>
  /** Colour mixed into the glass; its alpha is how strongly. */
  tintColor?: ColorValue
  /** 'regular' is frosted glass; 'clear' barely blurs. */
  variant?: CodegenTypes.WithDefault<'regular' | 'clear', 'regular'>
  colorScheme?: CodegenTypes.WithDefault<'light' | 'dark' | 'system', 'system'>
  /** Grow, magnify and light up under the finger while touched. */
  interactive?: boolean
  /** The soft drop shadow under the glass. */
  glassShadow?: CodegenTypes.WithDefault<boolean, true>
}

export default codegenNativeComponent<NativeProps>('NativeLiquidGlassView')
