<template>
  <teleport to="body">
    <div v-if="modelValue" class="modal-scrim" @click.self="requestClose">
      <div class="modal" :class="{ 'modal-confirm': variant === 'confirm' }" :style="{ maxWidth: width }">
        <div v-if="variant !== 'confirm'" class="modal-head">
          <b>{{ title }}</b>
          <button class="icon-btn" title="关闭" @click="requestClose">✕</button>
        </div>
        <div v-else class="modal-confirm-title">{{ title }}</div>
        <div class="modal-body">
          <slot />
        </div>
        <div v-if="$slots.foot" class="modal-foot" :class="{ 'modal-foot-end': variant === 'confirm' }">
          <slot name="foot" />
        </div>
      </div>
    </div>
  </teleport>
</template>

<script setup lang="ts">
const props = withDefaults(
  defineProps<{
    modelValue: boolean;
    title: string;
    width?: string;
    /** confirm：确认卡片——无关闭按钮、标题融入正文、按钮右对齐、无分割线 */
    variant?: "default" | "confirm";
    /**
     * 守卫关闭：开启后点蒙层 / 关闭按钮不再直接 update:modelValue=false，
     * 而是发出 request-close 事件，由父组件决定（如弹确认、存草稿）。
     */
    guardClose?: boolean;
  }>(),
  { width: "620px", variant: "default", guardClose: false },
);

const emit = defineEmits<{
  (e: "update:modelValue", v: boolean): void;
  (e: "request-close"): void;
}>();

function requestClose() {
  if (props.guardClose) {
    emit("request-close");
    return;
  }
  emit("update:modelValue", false);
}
</script>
