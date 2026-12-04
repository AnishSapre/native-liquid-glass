import React from 'react'
import { type ViewProps } from 'react-native'
import NativeLiquidGlassView, { type NativeProps } from './NativeLiquidGlassViewNativeComponent'

export type GlassViewProps = ViewProps &
  Pick<NativeProps, 'tintColor' | 'variant' | 'colorScheme' | 'interactive'> & {
    /** Corner radius in dp. Leave unset for a capsule. */
    cornerRadius?: number
    /** The soft drop shadow under the glass (Android; iOS glass draws its own). Default true. */
    shadow?: boolean
  }

/**
 * A view with liquid glass behind its children. On iOS it is Apple's own glass (UIGlassEffect
 * on iOS 26, a system material blur before that). On Android this package draws the glass
 * live (see `glassTier` for what each Android version gets).
 */
export const GlassView = ({ cornerRadius, shadow = true, tintColor, variant, colorScheme, interactive, style, ...rest }: GlassViewProps) => (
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
