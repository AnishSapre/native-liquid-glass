import React from 'react'
import { Platform, View, type ViewProps } from 'react-native'
import NativeLiquidGlassView, { type NativeProps } from './NativeLiquidGlassViewNativeComponent'

export type GlassViewProps = ViewProps &
  Pick<NativeProps, 'tintColor' | 'variant' | 'colorScheme' | 'interactive'> & {
    /** Corner radius in dp. Leave unset for a capsule. */
    cornerRadius?: number
    /** The soft drop shadow under the glass. Default true. */
    shadow?: boolean
  }

/**
 * A view with liquid glass behind its children. On Android the glass is drawn live by this
 * package (see `glassTier` for what each Android version gets). On iOS it renders a plain
 * translucent View for now.
 */
export const GlassView = ({ cornerRadius, shadow = true, tintColor, variant, colorScheme, interactive, style, ...rest }: GlassViewProps) => {
  if (Platform.OS !== 'android') {
    return (
      <View
        {...rest}
        style={[{ backgroundColor: 'rgba(255,255,255,0.55)', borderRadius: cornerRadius ?? 999, overflow: 'hidden' }, style]}
      />
    )
  }
  return (
    <NativeLiquidGlassView
      {...rest}
      style={style}
      cornerRadius={cornerRadius ?? -1}
      glassShadow={shadow}
      tintColor={tintColor}
      variant={variant}
      colorScheme={colorScheme}
      interactive={interactive}
    />
  )
}
