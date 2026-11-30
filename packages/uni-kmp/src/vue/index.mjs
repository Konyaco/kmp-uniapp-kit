import { shallowRef, onUnmounted } from "vue";
import { assertSetDataSafe } from "../dev/assertSetDataSafe.mjs";

/**
 * 通用 KMP ViewModel 接入 Composable：
 * 1. 使用 `shallowRef` 承接 KMP 发射的不可变 POJO 快照，避免 Vue 3 深层 Proxy 遍历大列表；
 * 2. 组件/页面卸载时自动执行 `unsubscribe()` + `vm.dispose()`（触发 Kotlin `ViewModelStore.clear()`）。
 */
export function useSharedViewModel(factory, options = {}) {
  const vm = factory();
  const checkSetData = options.validateSetData === true;

  if (checkSetData) {
    assertSetDataSafe(vm.initialState);
  }

  const state = shallowRef(vm.initialState);

  const unsubscribe = vm.subscribe((next) => {
    if (checkSetData) {
      assertSetDataSafe(next);
    }
    state.value = next;
  });

  onUnmounted(() => {
    unsubscribe();
    vm.dispose();
  });

  return { state, vm };
}

/**
 * 细粒度状态切片订阅 Composable（搭配 Kotlin `JsStateBridge.select(...)` 导出的 `JsStateSlice`）：
 * 仅当目标切片变化时触发更新，不负责 dispose 宿主 ViewModel（由宿主 `useSharedViewModel` 统一释放）。
 */
export function useSharedSlice(slice, options = {}) {
  const checkSetData = options.validateSetData === true;

  if (checkSetData) {
    assertSetDataSafe(slice.initialValue);
  }

  const state = shallowRef(slice.initialValue);

  const unsubscribe = slice.subscribe((next) => {
    if (checkSetData) {
      assertSetDataSafe(next);
    }
    state.value = next;
  });

  onUnmounted(() => {
    unsubscribe();
  });

  return state;
}
