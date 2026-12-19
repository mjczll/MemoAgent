<template>
  <div ref="root" class="filter-dropdown" @focusout="onFocusOut" @keydown.esc.stop.prevent="close(true)">
    <button
      ref="trigger"
      type="button"
      class="filter-field filter-control filter-trigger"
      :aria-label="[ariaLabel || label, selectedText].filter(Boolean).join('，')"
      :aria-expanded="open"
      @click="open ? close() : show()"
      @keydown.down.prevent="show()"
    >
      <span v-if="label" class="filter-label">{{ label }}</span>
      <span class="filter-value">{{ selectedText }}</span>
      <span class="filter-chevron" aria-hidden="true" />
    </button>
    <div v-if="open" class="filter-options" role="group" :aria-label="ariaLabel || label">
      <button
        v-for="option in options"
        :key="option.value"
        type="button"
        class="filter-option"
        :aria-pressed="option.value === modelValue"
        @click="choose(option.value)"
      >
        <span>{{ option.label }}</span>
        <span v-if="option.count !== undefined" class="filter-count">{{ option.count }}</span>
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from "vue";
import type { FilterOption } from "./filterOption";

const props = defineProps<{
  modelValue: string;
  options: FilterOption[];
  label?: string;
  ariaLabel?: string;
}>();

const emit = defineEmits<{ (e: "update:modelValue", value: string): void }>();
const root = ref<HTMLElement>();
const trigger = ref<HTMLButtonElement>();
const open = ref(false);

const selectedText = computed(() => {
  const option = props.options.find(({ value }) => value === props.modelValue) ?? props.options[0];
  if (!option) return "请选择";
  return option.count === undefined ? option.label : `${option.label}（${option.count}）`;
});

async function show() {
  open.value = true;
  await nextTick();
  const options = root.value?.querySelectorAll<HTMLButtonElement>(".filter-option");
  const selected = Array.from(options ?? []).find((option) => option.getAttribute("aria-pressed") === "true");
  (selected ?? options?.[0])?.focus();
}

function close(restoreFocus = false) {
  if (restoreFocus) trigger.value?.focus();
  open.value = false;
}

function choose(value: string) {
  if (value !== props.modelValue) emit("update:modelValue", value);
  close(true);
}

function onFocusOut(event: FocusEvent) {
  if (!root.value?.contains(event.relatedTarget as Node | null)) close();
}

function onOutsidePointer(event: PointerEvent) {
  if (!root.value?.contains(event.target as Node)) close();
}

onMounted(() => document.addEventListener("pointerdown", onOutsidePointer));
onUnmounted(() => document.removeEventListener("pointerdown", onOutsidePointer));
</script>

<style scoped>
.filter-dropdown {
  position: relative;
  min-width: 0;
}

.filter-trigger {
  width: 100%;
  justify-content: space-between;
  gap: 10px;
  color: var(--ink);
  font: inherit;
  font-size: var(--filter-font-size);
  cursor: pointer;
}

.filter-value {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.filter-chevron {
  flex: 0 0 6px;
  height: 6px;
  margin: -3px 3px 0;
  border-right: 1px solid currentColor;
  border-bottom: 1px solid currentColor;
  transform: rotate(45deg);
}

.filter-options {
  position: absolute;
  z-index: 10;
  inset: calc(100% + 6px) 0 auto auto;
  box-sizing: border-box;
  width: max-content;
  min-width: max(100%, 156px);
  max-width: min(260px, calc(100vw - 32px));
  max-height: 240px;
  overflow: auto;
  padding: 4px;
  background: var(--surface);
  border: 1px solid var(--line-2);
  border-radius: 8px;
  box-shadow: 0 8px 24px rgb(0 0 0 / 20%);
}

.filter-option {
  display: flex;
  width: 100%;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 7px 9px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: var(--filter-font-size);
  text-align: left;
  overflow-wrap: anywhere;
  cursor: pointer;
}

.filter-option[aria-pressed="true"] {
  background: var(--surface-2);
  font-weight: 600;
}

.filter-option:hover {
  background: var(--hover);
}

.filter-trigger:focus-visible,
.filter-option:focus-visible {
  outline: 1px solid var(--mute);
  outline-offset: -2px;
}

.filter-count {
  color: var(--mute);
  font-variant-numeric: tabular-nums;
}
</style>
