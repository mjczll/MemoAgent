import { useRouter } from "vue-router";

/**
 * 统一的「返回上一级」行为：有站内来路就 router.back()；
 * 无来路（直接刷新 / 新标签打开详情页）时退到 fallback 路由，避免退出站点。
 */
export function useGoBack(fallback: string) {
  const router = useRouter();
  return () => {
    const state = window.history.state as { back?: unknown } | null;
    if (state && state.back != null) router.back();
    else void router.push(fallback);
  };
}
