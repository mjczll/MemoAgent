import { request } from "./http";

/** 导出前的统计：与后端 ObsidianPreviewVO 对齐 */
export interface ObsidianPreview {
  diaries: number;
  experiences: number;
  knowledge: number;
  total: number;
}

export function fetchObsidianPreview(): Promise<ObsidianPreview> {
  return request<ObsidianPreview>("/api/obsidian/preview");
}

/**
 * 下载 zip 包。用 fetch + blob 而不是 <a download> 直连：后端异常时返回的是 JSON + 非 200，
 * 直连会把错误存成一个打不开的 zip，这里能正确抛出并提示。
 */
export async function downloadObsidianZip(): Promise<{ bytes: number }> {
  let response: Response;
  try {
    response = await fetch("/api/obsidian/export");
  } catch {
    throw new Error("无法连接后端，请确认服务已启动");
  }
  if (!response.ok) {
    throw new Error(`导出失败（HTTP ${response.status}）`);
  }
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = `memoagent-obsidian-${new Date().toISOString().slice(0, 10)}.zip`;
  anchor.style.display = "none";
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(url);
  return { bytes: blob.size };
}
