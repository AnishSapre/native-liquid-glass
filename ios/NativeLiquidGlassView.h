#import <React/RCTViewComponentView.h>
#import <UIKit/UIKit.h>

NS_ASSUME_NONNULL_BEGIN

/// <GlassView> on iOS: Apple's own liquid glass (UIGlassEffect, iOS 26+) in a
/// UIVisualEffectView, with React Native children in its contentView.
@interface NativeLiquidGlassView : RCTViewComponentView
@end

NS_ASSUME_NONNULL_END
