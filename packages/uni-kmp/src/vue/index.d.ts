import type { ShallowRef } from "vue";

export interface JsStateBridgeHandle<TState> {
  readonly initialState: TState;
  subscribe(onChange: (next: TState) => void): () => void;
  dispose(): void;
}

export interface JsStateSliceHandle<TSlice> {
  readonly initialValue: TSlice;
  subscribe(onChange: (next: TSlice) => void): () => void;
}

export interface SharedHookOptions {
  /** 开启后在每次状态到达时执行 assertSetDataSafe，推荐仅在 dev 模式打开 */
  validateSetData?: boolean;
}

export declare function useSharedViewModel<TState, TVm extends JsStateBridgeHandle<TState>>(
  factory: () => TVm,
  options?: SharedHookOptions,
): {
  state: ShallowRef<TState>;
  vm: TVm;
};

export declare function useSharedSlice<TSlice>(
  slice: JsStateSliceHandle<TSlice>,
  options?: SharedHookOptions,
): ShallowRef<TSlice>;
