import { request } from "./http";

export interface DiaryFollowUp {
  id: number;
  diaryId: number;
  title: string;
  conversationId: number;
  messageId: number;
  content: string;
  status: "draft" | "saved" | "discarded";
  createdAt: string;
}

const path = "/api/diary-follow-ups";

export function listDiaryFollowUps(filter?: { diaryId: string } | { conversationId: string }) {
  const query = filter ? `?${new URLSearchParams(filter)}` : "";
  return request<DiaryFollowUp[]>(path + query);
}

export function createDiaryFollowUp(messageId: number) {
  return request<DiaryFollowUp>(`${path}/from-message/${messageId}`, { method: "POST" });
}

export function saveDiaryFollowUp(id: number, content: string) {
  return request<DiaryFollowUp>(`${path}/${id}/save`, { method: "POST", body: JSON.stringify({ content }) });
}

export function discardDiaryFollowUp(id: number) {
  return request<boolean>(`${path}/${id}`, { method: "DELETE" });
}
