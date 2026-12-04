import { TurboModuleRegistry, type CodegenTypes, type TurboModule } from 'react-native'

/** Android only: the glass engine's tuning values (see `GlassTuning` in the Kotlin code). */
export interface Spec extends TurboModule {
  /** Sets the named values (unknown names are ignored) and redraws all glass. */
  setTuning(values: CodegenTypes.UnsafeObject): void
  /** Back to the built-in values. */
  resetTuning(): void
  /** Every value by name. */
  getTuning(): CodegenTypes.UnsafeObject
}

export default TurboModuleRegistry.get<Spec>('LiquidGlassTuning')
