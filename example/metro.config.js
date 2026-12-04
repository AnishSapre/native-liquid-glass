const path = require('path')
const { getDefaultConfig, mergeConfig } = require('@react-native/metro-config')

// The example uses the local packages (symlinked by `file:` dependencies), so Metro has to
// watch them and resolve their imports (react, react-native) from this app.
const glassRoot = path.resolve(__dirname, '..')
const buttonRoot = path.resolve(__dirname, '../../native-glass-button')
const otherRoots = ['native-slider', 'native-segmented-control', 'native-tab-bar'].map(p =>
  path.resolve(__dirname, '../..', p),
)

const config = {
  watchFolders: [glassRoot, buttonRoot, ...otherRoots],
  resolver: {
    nodeModulesPaths: [path.resolve(__dirname, 'node_modules')],
    blockList: [
      new RegExp(`${glassRoot.replace(/[/\\.]/g, '\\$&')}/scripts/.*`),
      // Ruby gems installed by `bundle install` (CocoaPods) and iOS build output.
      new RegExp(`${__dirname.replace(/[/\\.]/g, '\\$&')}/(vendor|ios/build|ios/Pods)/.*`),
    ],
  },
}

module.exports = mergeConfig(getDefaultConfig(__dirname), config)
