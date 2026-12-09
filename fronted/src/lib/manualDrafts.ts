/**
 * 手动草稿：新建经验 / 新建知识弹窗在误关（点蒙层等）时保存的未完成表单。
 * 存 localStorage（与图谱设置同一先例），展示在草稿中心的「手动草稿」分区，
 * 点击可回到对应页面恢复继续填写。与 AI 对话草稿（conversation.status=drafted）无关。
 */

export type ManualDraftType = "experience" | "knowledge" | "diary";

export interface ManualDraft {
  id: string;
  type: ManualDraftType;
  /** 草稿列表展示用标题（取表单标题，空则用占位文案） */
  title: string;
  /** 表单原始字段，恢复时原样灌回 */
  payload: Record<string, string | number>;
  savedAt: string;
}

const KEY = "memoagent:manual-drafts";
const MAX = 20;

function read(): ManualDraft[] {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as ManualDraft[]) : [];
  } catch {
    return [];
  }
}

function write(drafts: ManualDraft[]) {
  localStorage.setItem(KEY, JSON.stringify(drafts));
}

export function listManualDrafts(): ManualDraft[] {
  return read().sort((a, b) => b.savedAt.localeCompare(a.savedAt));
}

export function getManualDraft(id: string): ManualDraft | undefined {
  return read().find((d) => d.id === id);
}

export function saveManualDraft(
  type: ManualDraftType,
  title: string,
  payload: Record<string, string | number>,
): ManualDraft {
  const drafts = read();
  const draft: ManualDraft = {
    id: `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`,
    type,
    title:
      title.trim() ||
      (type === "experience" ? "未命名经验" : type === "knowledge" ? "未命名知识" : "未命名日记"),
    payload,
    savedAt: new Date().toISOString(),
  };
  // 上限保护：超出时丢最旧的
  while (drafts.length >= MAX) {
    drafts.shift();
  }
  drafts.push(draft);
  write(drafts);
  return draft;
}

export function removeManualDraft(id: string) {
  write(read().filter((d) => d.id !== id));
}

/** 覆盖已有草稿（恢复后再存时不产生重复条目）；草稿已被删时退化为新建 */
export function updateManualDraft(
  id: string,
  type: ManualDraftType,
  title: string,
  payload: Record<string, string | number>,
): ManualDraft {
  const drafts = read();
  const idx = drafts.findIndex((d) => d.id === id);
  if (idx === -1) {
    return saveManualDraft(type, title, payload);
  }
  drafts[idx] = {
    ...drafts[idx],
    type,
    title: title.trim() || drafts[idx].title,
    payload,
    savedAt: new Date().toISOString(),
  };
  write(drafts);
  return drafts[idx];
}
