<template>
  <div class="shell" :class="{ 'shell--collapsed': railCollapsed }">
    <SnowFall />
    <AppRail
      :open="railOpen"
      :collapsed="railCollapsed"
      @navigate="closeRail"
      @toggle-collapse="toggleCollapse"
    />
    <div v-if="railOpen && !railCollapsed" class="scrim" @click="closeRail" />

    <main class="main" :class="{ 'main--chat': showTopbarTitle }">
      <AppTopbar
        @toggle-rail="toggleMobile"
        :title="titleLabel"
        :title-editable="titleEditable"
        :show-title="showTopbarTitle"
      />
      <div class="main-inner">
        <div class="main-stack" :class="innerClass">
          <router-view v-slot="{ Component }">
            <component :is="Component" />
          </router-view>
        </div>
      </div>
    </main>

    <ToastHost />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute } from "vue-router";
import AppRail from "@/components/shell/AppRail.vue";
import AppTopbar from "@/components/shell/AppTopbar.vue";
import SnowFall from "@/components/base/SnowFall.vue";
import ToastHost from "@/components/base/ToastHost.vue";
import { useLibraryStore } from "@/stores/library";
import { useConversationStore } from "@/stores/conversation";
import { useUiStore } from "@/stores/ui";

const route = useRoute();
const conversations = useConversationStore();
const railOpen = ref(false);
const railCollapsed = ref(false);

// 折叠状态同步到 body：弹窗遮罩（teleport 到 body）靠 body.shell--collapsed
// 拿到折叠后的 --rail-w，才能与主区内容一样跟随侧栏开合偏移
watch(
  railCollapsed,
  (value) => {
    document.body.classList.toggle("shell--collapsed", value);
  },
  { immediate: true },
);

/** 与 app.css 的抽屉断点一致：窄屏下侧栏只有抽屉形态，没有「折叠成图标栏」 */
const mobileMq = window.matchMedia("(max-width: 860px)");

const innerClass = computed(() => {
  const width = route.meta.width as string | undefined;
  if (width === "wide") return "wide";
  if (width === "narrow") return "narrow";
  // Agent / 采访 / 图谱这类需要横向空间的页面给更宽的画布
  if (["conversation", "graph"].includes(String(route.name))) return "wide";
  return "";
});

const titleLabel = computed(() => {
  // 对话页用会话标题（标题就在顶栏里，位于分隔线上方）
  if (route.name === "conversation") {
    return conversations.current?.title || "对话";
  }
  return (route.meta.crumb as string | undefined) ?? "首页";
});
const showTopbarTitle = computed(() => route.name === "conversation");
const titleEditable = computed(() => false);

function toggleMobile() {
  railOpen.value = !railOpen.value;
}

function closeRail() {
  railOpen.value = false;
}

function toggleCollapse() {
  // 窄屏下折叠按钮已隐藏（CSS），这里是兜底：防止键盘焦点误触
  if (mobileMq.matches) return;
  railCollapsed.value = !railCollapsed.value;
  if (!railCollapsed.value) railOpen.value = false;
}

// 切换路由时自动收起移动端侧栏
watch(
  () => route.fullPath,
  () => {
    railOpen.value = false;
  },
);

onMounted(() => {
  useUiStore().hydrate();
  void useLibraryStore().hydrate();
  // 桌面 ↔ 窄屏切换时清状态：进窄屏退出折叠态（抽屉里要显示完整内容）并收起抽屉
  mobileMq.addEventListener("change", (event) => {
    if (event.matches) {
      railCollapsed.value = false;
      railOpen.value = false;
    }
  });
});
</script>

<style scoped>
/* 路由切换的 transition 已移除 —— 切换瞬时显示 */
</style>
