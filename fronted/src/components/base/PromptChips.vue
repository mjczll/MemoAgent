<template>
  <div class="chip-row" :style="{ justifyContent: justify }">
    <button v-for="item in items" :key="item" class="chip" @click="emit('pick', item)">
      {{ item }}
      <!-- 可删除模式：× 嵌在 chip 内右侧，点击只删记录不触发搜索 -->
      <span
        v-if="removable"
        class="chip-x"
        role="button"
        :aria-label="`删除记录 ${item}`"
        @click.stop="emit('remove', item)"
      >×</span>
    </button>
  </div>
</template>

<script setup lang="ts">
withDefaults(defineProps<{ items: string[]; justify?: string; removable?: boolean }>(), {
  justify: "flex-start",
  removable: false,
});
const emit = defineEmits<{ (e: "pick", value: string): void; (e: "remove", value: string): void }>();
</script>

<style scoped>
/* chip 内嵌删除叉：默认弱化，hover 提亮并垫个底色，热区稍大便于点击 */
.chip-x {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 14px;
  height: 14px;
  margin-right: -4px;
  margin-left: -1px;
  border-radius: 50%;
  color: var(--faint);
  font-size: 13px;
  line-height: 1;
  cursor: pointer;
  transition: color 0.14s, background 0.14s;
}

.chip-x:hover {
  color: var(--ink);
  background: var(--hover);
}
</style>
