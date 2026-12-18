<template>
  <div ref="picker" class="reference-picker" @keydown.esc.stop="close">
    <button ref="trigger" type="button" class="reference-plus" aria-label="添加引用" :aria-expanded="open" @click="toggle">
      <svg viewBox="0 0 16 16" width="16" height="16" aria-hidden="true"><path d="M8 3v10M3 8h10" /></svg>
    </button>
    <div v-if="selected.length" class="selected-references" aria-label="已选日记">
      <RouterLink v-for="diary in selected" :key="diary.id" class="selected-reference"
        :to="`/diaries/${diary.id}`" @click="emit('openDiary')"
        :title="diary.title" :aria-label="'打开日记 ' + diary.title" @keydown.backspace.prevent="emit('remove', diary.id)">
        <SvgIcon name="diary" size="14" />
        <span>{{ diary.title }}</span>
      </RouterLink>
    </div>
    <div v-if="open" class="reference-menu" :class="{ below }" aria-label="日记引用">
      <form class="reference-search" @submit.prevent="load">
        <SvgIcon name="search" />
        <input ref="searchBox" v-model="query" placeholder="搜索日记" aria-label="搜索日记" />
        <button class="link-btn sm" :disabled="busy">搜索</button>
      </form>
      <p v-if="error" class="small" role="alert">{{ error }}</p>
      <p v-else-if="busy" class="small faint" role="status">正在加载…</p>
      <p v-else-if="!results.length" class="small faint">没有匹配的日记</p>
      <button v-for="diary in results" :key="diary.id" type="button" class="reference-result"
        :disabled="selected.some(item => item.id === diary.id) || selected.length >= 5"
        @click="select(diary)">
        <SvgIcon name="diary" />
        <span>{{ diary.title }}</span>
        <span v-if="selected.some(item => item.id === diary.id)" class="faint small">已添加</span>
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { nextTick, ref, watch } from "vue";
import { listDiaries } from "@/api/diary";
import { errorMessage } from "@/api/http";
import type { Diary } from "@/types";
import SvgIcon from "@/components/base/SvgIcon.vue";

const props = defineProps<{ selected: Pick<Diary, "id" | "title">[]; below?: boolean }>();
const emit = defineEmits<{ select: [Pick<Diary, "id" | "title">]; remove: [id: string]; openDiary: [] }>();
const open = ref(false);
const busy = ref(false);
const query = ref("");
const error = ref("");
const results = ref<Diary[]>([]);
const searchBox = ref<HTMLInputElement | null>(null);
const trigger = ref<HTMLButtonElement | null>(null);
const picker = ref<HTMLElement | null>(null);

watch(open, (visible, _, onCleanup) => {
  if (!visible) return;
  const onOutsidePointer = (event: PointerEvent) => {
    if (event.target instanceof Node && !picker.value?.contains(event.target)) {
      open.value = false;
    }
  };
  document.addEventListener("pointerdown", onOutsidePointer, true);
  onCleanup(() => document.removeEventListener("pointerdown", onOutsidePointer, true));
});

async function load() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    results.value = (await listDiaries({ keyword: query.value.trim(), size: 12 })).records;
  } catch (failure) {
    error.value = errorMessage(failure, "无法加载日记");
  } finally {
    busy.value = false;
  }
}

function close() {
  open.value = false;
  trigger.value?.focus();
}
async function toggle() {
  open.value = !open.value;
  if (!open.value) return;
  void load();
  await nextTick();
  searchBox.value?.focus();
}

function select(diary: Diary) {
  if (props.selected.length >= 5 || props.selected.some(item => item.id === diary.id)) return;
  emit("select", { id: diary.id, title: diary.title });
  close();
}
</script>

<style scoped>
.reference-picker { display: flex; align-items: center; flex: 0 1 auto; min-width: 36px; max-width: 52%; height: 36px; }
.selected-references { display: flex; gap: 4px; min-width: 0; overflow-x: auto; scrollbar-width: thin; }
.selected-reference {
  display: inline-flex; flex: 0 0 auto; align-items: center; gap: 5px; max-width: min(180px, 27vw);
  padding: 4px 5px; border: 0; border-radius: 7px; background: transparent; color: var(--ink-2);
  cursor: pointer; white-space: nowrap; text-decoration: none;
}
.selected-reference:hover, .selected-reference:focus-visible { background: var(--paper); color: var(--ink); }
.selected-reference > span:first-of-type { min-width: 0; overflow: hidden; text-overflow: ellipsis; }
.selected-reference :deep(svg) { flex: none; }
.reference-plus {
  display: grid; place-items: center; flex: 0 0 36px; width: 36px; height: 36px; padding: 0;
  border: 1px solid transparent; border-radius: 50%; color: var(--ink); background: transparent; cursor: pointer;
}
.reference-plus svg { fill: none; stroke: currentColor; stroke-width: 1.5; stroke-linecap: round; }
.reference-plus:hover, .reference-plus:focus-visible { border-color: var(--line-2); }
.reference-menu {
  position: absolute; bottom: calc(100% + 6px); inset-inline: 0; z-index: 5;
  max-height: min(340px, 42dvh); overflow: auto; padding: 6px;
  border: 1px solid var(--line-2); border-radius: 16px;
  background: var(--surface); box-shadow: 0 12px 30px rgb(0 0 0 / 28%);
}
.reference-menu.below { top: calc(100% + 6px); bottom: auto; }
.reference-search, .reference-result { display: flex; align-items: center; gap: 10px; padding: 8px 10px; }
.reference-search { border-bottom: 1px solid var(--line-2); margin-bottom: 4px; color: var(--ink-2); }
.reference-search input { min-width: 0; flex: 1; border: 0; background: transparent; color: var(--ink); font: inherit; }
.reference-result { width: 100%; min-height: 36px; text-align: left; border: 0; border-radius: 9px; color: var(--ink); background: transparent; cursor: pointer; }
.reference-result:hover:not(:disabled), .reference-result:focus-visible { background: var(--paper); }
.reference-result:disabled { opacity: .55; cursor: default; }
.reference-result > span:first-of-type { flex: 1; overflow-wrap: anywhere; }
.reference-result :deep(svg) { flex: none; color: var(--ink-2); }
.reference-menu p { margin: 8px 10px; }
</style>
