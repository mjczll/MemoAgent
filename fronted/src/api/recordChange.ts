import { request } from "./http";
import type { HitKind } from "./search";

export type RecordOperation = "add" | "trim" | "delete" | "revise";

export interface RecordChangeIntent {
  operation: RecordOperation;
  instruction: string;
  keyword: string;
  kind?: HitKind;
  diaryId?: number;
  workingCopy?: Record<string, string>;
}

export function detectRecordChange(text: string): RecordChangeIntent | null {
  if (/^(?:请|麻烦|帮我|还是|暂时|先)*[，,\s]*(?:不要|不用|别|是否)/.test(text)) return null;
  const quoted = text.match(/《([^》]+)》|「([^」]+)」/);
  const kind = /日记/.test(text) ? "diary" : /知识/.test(text) ? "knowledge" : /经验/.test(text) ? "experience" : undefined;
  if (!kind && !quoted && !/记录|条目/.test(text)) return null;
  const command = text.replace(/^(?:请|麻烦|帮我|能否|可以){1,4}/, "").trim();
  let operation: RecordOperation;
  if (/^(?:把.{1,100})?(?:删除|删掉|移除|删去|删减|精简)/.test(command)) {
    operation = /里面|里的|正文|段落|这一段|相关内容|重复内容|删去|删减|精简/.test(command) ? "trim" : "delete";
  } else if (/^(?:给|往|在|把)?.{0,100}(?:补充|补写|追加|加上|补进)/.test(command)
      && /^(?:给|往|在|把|补充|补写|追加)/.test(command)) {
    operation = "add";
  } else {
    return null;
  }
  return { operation, instruction: text, keyword: quoted?.[1] ?? quoted?.[2] ?? "", kind };
}

export async function previewRecordChange(kind: HitKind, id: number, operation: "add" | "trim" | "revise", instruction: string,
  workingCopy?: Record<string, string>) {
  const result = await request<{ fields: Record<string, string> }>("/api/record-changes/preview", {
    method: "POST",
    body: JSON.stringify({ kind, id, operation, instruction, workingCopy }),
  });
  return result.fields;
}
