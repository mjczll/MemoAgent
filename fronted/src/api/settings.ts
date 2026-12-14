import { request } from "./http";

/** 接口协议形式：openai（OpenAI 兼容）或 anthropic（Anthropic Messages API）。 */
export type AiProvider = "openai" | "anthropic";

/** 单个模型通道的连接参数。apiKey 传空串表示沿用已保存的旧值。 */
export interface AiModelSettings {
  provider?: AiProvider;
  baseUrl: string;
  apiKey: string;
  model: string;
  temperature?: number | null;
}

/** 模型接入状态（后端已脱敏）。 */
export interface AiModelStatus {
  configured: boolean;
  provider?: AiProvider;
  baseUrl?: string;
  model?: string;
  apiKeyMasked?: string;
  temperature?: number | null;
  vectorDimensions?: number;
}

export interface AiSettingsStatus {
  chat: AiModelStatus;
  embedding: AiModelStatus;
}

export interface AiSettingsTestResult {
  /** 对话模型的实际回应（证明链路打通）。 */
  chatReply?: string;
  /** 向量模型输出的维度。 */
  dimensions?: number;
}

/** 当前接入状态。 */
export function getAiSettings(): Promise<AiSettingsStatus> {
  return request<AiSettingsStatus>("/api/settings/ai");
}

/** 保存接入（后端先试连再落盘并热生效）。两段互相独立，只传要改的那段。 */
export function saveAiSettings(payload: {
  chat?: AiModelSettings;
  embedding?: AiModelSettings;
}): Promise<AiSettingsStatus> {
  return request<AiSettingsStatus>("/api/settings/ai", {
    method: "PUT",
    body: JSON.stringify(payload),
  });
}

/** 只试连不保存。 */
export function testAiSettings(payload: {
  chat?: AiModelSettings;
  embedding?: AiModelSettings;
}): Promise<AiSettingsTestResult> {
  return request<AiSettingsTestResult>("/api/settings/ai/test", {
    method: "POST",
    body: JSON.stringify(payload),
  });
}

/** 拉取该连接下的可用模型列表（只读，不落盘）。apiKey 传空串沿用旧值。 */
export function listAiModels(payload: {
  chat?: AiModelSettings;
  embedding?: AiModelSettings;
}): Promise<string[]> {
  return request<string[]>("/api/settings/ai/models", {
    method: "POST",
    body: JSON.stringify(payload),
  });
}

/** 断开接入。 */
export function resetAiSettings(target: "chat" | "embedding"): Promise<AiSettingsStatus> {
  return request<AiSettingsStatus>(`/api/settings/ai/${target}`, { method: "DELETE" });
}
