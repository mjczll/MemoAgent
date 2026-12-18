<template>
  <ChatMessage :message="{ id: 'follow-up-' + item.id, role: 'ai', text: '' }">
    <template #body>
      <div class="follow-up" :id="'follow-up-' + item.id">
        <span class="small faint">{{ item.status === "saved" ? "AI 补充 · 已保存" : "AI 补充草稿" }}</span>
        <b>{{ item.title }}</b>
        <p v-if="!editing">{{ item.content }}</p>
        <textarea v-else v-model="content" aria-label="补充内容" rows="4" maxlength="4000" :disabled="busy" />
        <div v-if="item.status === 'draft'" class="row">
          <button v-if="!editing" class="btn sm primary" @click="open">预览草稿</button>
          <template v-else>
            <button class="btn sm" :disabled="busy" @click="editing = false">取消</button>
            <button class="btn sm primary" :disabled="busy || !content.trim()" @click="save">保存补充</button>
          </template>
        </div>
        <RouterLink v-else class="btn sm" :to="`/diaries/${item.diaryId}`">查看日记</RouterLink>
      </div>
    </template>
  </ChatMessage>
</template>

<script setup lang="ts">
import { ref } from "vue";
import ChatMessage from "./ChatMessage.vue";
import { saveDiaryFollowUp, type DiaryFollowUp } from "@/api/diaryFollowUp";
import { errorMessage } from "@/api/http";
import { useUiStore } from "@/stores/ui";

const props = defineProps<{ item: DiaryFollowUp }>();
const emit = defineEmits<{ saved: [DiaryFollowUp] }>();
const ui = useUiStore();
const content = ref("");
const editing = ref(false);
const busy = ref(false);

function open() {
  content.value = props.item.content;
  editing.value = true;
}

async function save() {
  if (busy.value) return;
  busy.value = true;
  try {
    emit("saved", await saveDiaryFollowUp(props.item.id, content.value));
    editing.value = false;
    ui.toast("已补充到原日记");
  } catch (error) {
    ui.toast(errorMessage(error, "保存补充失败"), "error");
  } finally {
    busy.value = false;
  }
}
</script>

<style scoped>
.follow-up { display: grid; gap: 8px; min-width: min(280px, 55vw); }
p { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
textarea { width: 100%; resize: vertical; color: inherit; background: var(--paper); border: 1px solid var(--line-2); border-radius: 8px; padding: 8px; }
.row { gap: 8px; }
.btn { justify-self: start; }
</style>
