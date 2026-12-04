// Android only for now: on iOS, <GlassView> falls back to a plain translucent View and the
// component packages use Apple's own glass, so there is nothing to link.
module.exports = {
  dependency: {
    platforms: {
      ios: null,
    },
  },
}
