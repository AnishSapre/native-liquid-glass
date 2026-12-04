#import "NativeLiquidGlassView.h"

#import <react/renderer/components/NativeLiquidGlassSpec/ComponentDescriptors.h>
#import <react/renderer/components/NativeLiquidGlassSpec/Props.h>
#import <react/renderer/components/NativeLiquidGlassSpec/RCTComponentViewHelpers.h>

#import <React/RCTConversions.h>
#import <React/RCTFabricComponentsPlugins.h>

using namespace facebook::react;

@interface NativeLiquidGlassView () <RCTNativeLiquidGlassViewViewProtocol>
@end

@implementation NativeLiquidGlassView {
  UIVisualEffectView *_effectView;
  /// Corner radius in points; negative means a capsule.
  CGFloat _cornerRadius;
  BOOL _isGlass;
}

+ (ComponentDescriptorProvider)componentDescriptorProvider
{
  return concreteComponentDescriptorProvider<NativeLiquidGlassViewComponentDescriptor>();
}

- (instancetype)initWithFrame:(CGRect)frame
{
  if (self = [super initWithFrame:frame]) {
    static const auto defaultProps = std::make_shared<const NativeLiquidGlassViewProps>();
    _props = defaultProps;
    _cornerRadius = -1;

    _effectView = [[UIVisualEffectView alloc] initWithEffect:nil];
    _effectView.frame = self.bounds;
    _effectView.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    [self addSubview:_effectView];
  }
  return self;
}

/// UIGlassEffect (iOS 26), looked up by name so this still compiles with older SDKs and runs
/// on older iOS; there it falls back to a system material blur.
static UIVisualEffect *MakeEffect(BOOL clear, UIColor *_Nullable tint, BOOL interactive, BOOL *isGlass)
{
  Class glassClass = NSClassFromString(@"UIGlassEffect");
  SEL make = NSSelectorFromString(@"effectWithStyle:");
  if (glassClass && [glassClass respondsToSelector:make]) {
    // UIGlassEffectStyleRegular = 0, UIGlassEffectStyleClear = 1.
    UIVisualEffect *(*makeEffect)(id, SEL, NSInteger) =
        (UIVisualEffect * (*)(id, SEL, NSInteger))[glassClass methodForSelector:make];
    UIVisualEffect *effect = makeEffect(glassClass, make, clear ? 1 : 0);
    if (tint && [effect respondsToSelector:NSSelectorFromString(@"setTintColor:")]) {
      [effect setValue:tint forKey:@"tintColor"];
    }
    if ([effect respondsToSelector:NSSelectorFromString(@"setInteractive:")]) {
      [effect setValue:@(interactive) forKey:@"interactive"];
    }
    *isGlass = YES;
    return effect;
  }
  *isGlass = NO;
  return [UIBlurEffect effectWithStyle:clear ? UIBlurEffectStyleSystemUltraThinMaterial : UIBlurEffectStyleSystemThinMaterial];
}

- (void)updateProps:(Props::Shared const &)props oldProps:(Props::Shared const &)oldProps
{
  const auto &p = *std::static_pointer_cast<NativeLiquidGlassViewProps const>(props);

  _cornerRadius = p.cornerRadius;
  UIColor *tint = RCTUIColorFromSharedColor(p.tintColor);
  BOOL isGlass = NO;
  _effectView.effect = MakeEffect(p.variant == NativeLiquidGlassViewVariant::Clear, tint, p.interactive, &isGlass);
  _isGlass = isGlass;
  // Glass tints itself; the blur fallback gets the tint as a wash over its content.
  _effectView.contentView.backgroundColor = isGlass ? nil : tint;

  switch (p.colorScheme) {
    case NativeLiquidGlassViewColorScheme::Light:
      _effectView.overrideUserInterfaceStyle = UIUserInterfaceStyleLight;
      break;
    case NativeLiquidGlassViewColorScheme::Dark:
      _effectView.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;
      break;
    case NativeLiquidGlassViewColorScheme::System:
      _effectView.overrideUserInterfaceStyle = UIUserInterfaceStyleUnspecified;
      break;
  }

  [super updateProps:props oldProps:oldProps];
  [self setNeedsLayout];
}

- (void)layoutSubviews
{
  [super layoutSubviews];
  CGSize size = self.bounds.size;
  CGFloat capsule = MIN(size.width, size.height) / 2;
  _effectView.layer.cornerRadius = _cornerRadius < 0 ? capsule : MIN(_cornerRadius, capsule);
  _effectView.layer.cornerCurve = kCACornerCurveContinuous;
  // Glass shapes itself from the corner radius (and must not be clipped, or its interactive
  // bounce is cut off); the blur fallback needs the clip.
  _effectView.clipsToBounds = !_isGlass;
}

// Children go inside the effect view, so glass treats them as its content (legibility,
// interactive response) rather than as views floating above it.
- (void)mountChildComponentView:(UIView<RCTComponentViewProtocol> *)childComponentView index:(NSInteger)index
{
  [_effectView.contentView insertSubview:childComponentView atIndex:index];
}

- (void)unmountChildComponentView:(UIView<RCTComponentViewProtocol> *)childComponentView index:(NSInteger)index
{
  [childComponentView removeFromSuperview];
}

- (void)prepareForRecycle
{
  [super prepareForRecycle];
  _effectView.effect = nil;
  _cornerRadius = -1;
}

@end

Class<RCTComponentViewProtocol> NativeLiquidGlassViewCls(void)
{
  return NativeLiquidGlassView.class;
}
