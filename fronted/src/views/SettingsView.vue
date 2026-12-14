<template>
  <div class="fade-in settings-page">
    <div class="page-head">
      <div class="grow">
        <h1 class="h1">设置</h1>
        <p class="lede" style="margin-bottom: 0">管理你的数据与知识导出</p>
      </div>
    </div>

    <div class="sections">
      <!-- 数据 -->
      <section class="pane">
        <h2 class="pane-title">数据</h2>
        <div class="stats">
          <div class="stat-cell">
            <b>{{ stats.diaries }}</b>
            <span>日记</span>
          </div>
          <div class="stat-cell">
            <b>{{ stats.experiences }}</b>
            <span>经验</span>
          </div>
          <div class="stat-cell">
            <b>{{ stats.knowledge }}</b>
            <span>知识</span>
          </div>
        </div>
        <p class="pane-foot">最近更新 {{ lastUpdatedText }}</p>
      </section>

      <!-- Obsidian：整个页面唯一的主操作。移动端本机没有 Obsidian，交互区（状态/导入/连接）
           一概不渲染——只保留下载 Markdown 包这条真正可用的导出方式，避免模棱两可的「已连接」 -->
      <section class="pane">
        <h2 class="pane-title">Obsidian</h2>

        <template v-if="isMobile">
          <div class="stack" style="gap: 8px">
            <p class="item-hint" style="margin: 0">
              导入 Obsidian 需要在电脑端完成。这里下载 Markdown 包，可用手机版 Obsidian 或任意 Markdown 应用查看。
            </p>
            <button class="btn sm block" :disabled="obsidianBusy" @click="exportObsidianZip">
              下载 Markdown 包（{{ obsidian.total }} 篇）
            </button>
            <p v-if="obsidianError" class="item-hint" style="margin: 0; color: var(--danger)">
              {{ obsidianError }}
            </p>
          </div>
        </template>

        <template v-else>
          <div class="status">
            <span class="dot" :class="obsidianStatus.tone" />
            <div class="status-main">
              <div class="item-label">{{ obsidianStatus.label }}</div>
              <div class="item-hint">{{ obsidianStatus.hint }}</div>
            </div>
          </div>

          <template v-if="plugin.paired">
            <button
              class="btn primary lg block action"
              :disabled="importing || obsidianBusy"
              @click="startPluginImport"
            >
              {{ importButtonText }}
            </button>

            <div v-if="task" class="stack" style="gap: 6px">
              <div
                style="height: 4px; border-radius: 999px; background: var(--line-2); overflow: hidden"
              >
                <div
                  :style="{
                    width: progressPercent + '%',
                    height: '100%',
                    background: taskFailed ? 'var(--danger)' : 'var(--accent)',
                    transition: 'width .2s ease',
                  }"
                />
              </div>
              <p class="item-hint" style="margin: 0">{{ taskText }}</p>
              <p
                v-if="task.problems?.length"
                class="item-hint"
                style="margin: 0; color: var(--danger); word-break: break-all"
              >
                首个问题：{{ task.problems[0]?.path
                }}<template v-if="task.problems[0]?.error">（{{ task.problems[0]?.error }}）</template>
              </p>
            </div>

            <p
              v-if="plugin.lastActiveAt && !pluginOnline && !importing"
              class="item-hint"
              style="margin: 0"
            >
              打开 Obsidian 后，未完成的任务会自动继续。
            </p>

            <p class="pane-foot">
              <template v-if="lastSync">最近同步 {{ formatSyncTime(lastSync.at) }} 写入 {{ lastSync.success }} 篇</template>
              <template v-else>还没有从这个设备同步过</template>
              <span class="sep"></span>
              <button class="link-btn" @click="connectObsidian">重新连接</button>
            </p>
          </template>

          <template v-else>
            <button class="btn primary lg block action" :disabled="installing" @click="connectObsidian">
              {{ installing ? "正在准备…" : "连接 Obsidian" }}
            </button>
            <p class="pane-foot">
              连一次，之后点一下就写进你电脑上 Obsidian 的 MemoAgent/ 目录。不用选目录，也不用记服务器地址。
            </p>
          </template>

          <details class="more">
            <summary>其他导入方式</summary>
            <div class="stack" style="gap: 8px; margin-top: 10px">
              <p class="item-hint" style="margin: 0">
                没装 Obsidian、或想自己决定放在哪里：下载 Markdown 包，解压到任意目录。
              </p>
              <button class="btn sm" :disabled="obsidianBusy" @click="exportObsidianZip">
                下载 Markdown 包（{{ obsidian.total }} 篇）
              </button>
              <p v-if="obsidianError" class="item-hint" style="margin: 0; color: var(--danger)">
                {{ obsidianError }}
              </p>
            </div>
          </details>
        </template>
      </section>

      <!-- 高级：尽量不出现在视线中心 -->
      <section class="pane pane-quiet">
        <h2 class="pane-title">高级</h2>

        <!-- AI 模型：可折叠，接入后收起来保持页面安静 -->
        <details class="ai-fold">
          <summary>
            <div class="item-main">
              <div class="item-label">AI 模型</div>
              <div class="item-hint">{{ aiFoldHint }}</div>
            </div>
            <span class="fold-arrow">▸</span>
          </summary>

          <div class="fold-body">
            <!-- 对话模型 -->
            <div class="ai-block">
              <div class="ai-channel">
                <span class="dot" :class="chatStatus.tone" />
                <span class="ai-channel-title">对话模型</span>
              </div>
              <p v-if="chatStatus.hint" class="ai-channel-hint">{{ chatStatus.hint }}</p>

              <div class="ai-form">
                <div class="field">
                  <label>接口形式</label>
                  <select v-model="chatForm.provider" class="input">
                    <option value="openai">OpenAI 兼容</option>
                    <option value="anthropic">Anthropic</option>
                  </select>
                </div>
                <div class="field">
                  <label>接口地址</label>
                  <input
                    v-model="chatForm.baseUrl"
                    class="input"
                    :placeholder="chatForm.provider === 'anthropic' ? 'https://api.anthropic.com' : 'https://openrouter.ai/api'"
                    autocomplete="off"
                    spellcheck="false"
                  />
                </div>
                <div class="field">
                  <label>API Key</label>
                  <input
                    v-model="chatForm.apiKey"
                    class="input"
                    type="password"
                    :placeholder="chatKeyPlaceholder"
                    autocomplete="new-password"
                  />
                </div>
                <div class="field field-wide">
                  <label>模型名称</label>
                  <div class="model-picker" ref="chatPickerRef">
                    <div class="model-row">
                      <input
                        v-model="chatForm.model"
                        class="input"
                        :placeholder="chatForm.provider === 'anthropic' ? '如 claude-sonnet-4-5（需支持工具调用）' : '如 qwen/qwen3.5-…（需支持工具调用）'"
                        autocomplete="off"
                        spellcheck="false"
                        @focus="chatModelOptions.length && (chatPickerOpen = true)"
                      />
                      <button class="btn model-fetch-btn" :disabled="modelsBusy === 'chat'" @click="fetchModels('chat')">
                        {{ modelsBusy === "chat" ? "获取中…" : "获取列表" }}
                      </button>
                    </div>
                    <!-- 自定义下拉：datalist 在 Chrome 只显示十几条且无法定制样式，装不下几百个模型 -->
                    <div v-if="chatPickerOpen && chatModelOptions.length" class="model-panel">
                      <div class="model-panel-head">
                        {{ chatFiltered.length }} / {{ chatModelOptions.length }} 个模型，输入可过滤
                      </div>
                      <div class="model-list">
                        <button
                          v-for="id in chatFiltered"
                          :key="id"
                          type="button"
                          class="model-option"
                          :title="id"
                          @mousedown.prevent="selectModel('chat', id)"
                        >
                          {{ id }}
                        </button>
                        <p v-if="!chatFiltered.length" class="model-empty">
                          没有匹配「{{ chatForm.model }}」的模型
                        </p>
                      </div>
                    </div>
                  </div>
                </div>
              </div>

              <!-- 温度：高级选项，一般保持默认 -->
              <details class="ai-advanced">
                <summary>高级选项</summary>
                <div class="ai-form" style="margin-top: 10px">
                  <div class="field">
                    <label>温度（可选，{{ chatForm.provider === "anthropic" ? "0 ~ 1" : "0 ~ 2" }}）</label>
                    <input
                      v-model="chatForm.temperature"
                      class="input"
                      type="number"
                      step="0.1"
                      min="0"
                      :max="chatForm.provider === 'anthropic' ? 1 : 2"
                      placeholder="留空用服务端默认"
                    />
                  </div>
                </div>
              </details>

              <div class="ai-actions">
                <button class="btn sm" :disabled="aiBusy" @click="testChannel('chat')">测试连接</button>
                <button class="btn primary sm" :disabled="aiBusy" @click="saveChannel('chat')">
                  保存
                </button>
              </div>

              <p
                v-if="chatTestMsg"
                class="ai-result"
                :class="{ bad: !chatTestMsg.ok }"
              >
                <span v-if="chatTestMsg.ok" class="dot on" />
                <span class="ai-result-text">{{ chatTestMsg.text }}</span>
              </p>
            </div>

            <div class="hr" />

            <!-- 向量模型 -->
            <div class="ai-block">
              <div class="ai-channel">
                <span class="dot" :class="embedStatus.tone" />
                <span class="ai-channel-title">向量模型</span>
              </div>
              <p v-if="embedStatus.hint" class="ai-channel-hint">{{ embedStatus.hint }}</p>

              <div class="ai-form">
                <div class="field">
                  <label>接口形式</label>
                  <select v-model="embedForm.provider" class="input">
                    <option value="openai">OpenAI 兼容</option>
                  </select>
                </div>
                <div class="field">
                  <label>接口地址</label>
                  <input
                    v-model="embedForm.baseUrl"
                    class="input"
                    placeholder="http://localhost:11434 或百炼 compatible-mode"
                    autocomplete="off"
                    spellcheck="false"
                  />
                </div>
                <div class="field">
                  <label>API Key</label>
                  <input
                    v-model="embedForm.apiKey"
                    class="input"
                    type="password"
                    :placeholder="embedKeyPlaceholder"
                    autocomplete="new-password"
                  />
                </div>
                <div class="field field-wide">
                  <label>模型名称</label>
                  <div class="model-picker" ref="embedPickerRef">
                    <div class="model-row">
                      <input
                        v-model="embedForm.model"
                        class="input"
                        placeholder="如 bge-m3 / text-embedding-v3"
                        autocomplete="off"
                        spellcheck="false"
                        @focus="embedModelOptions.length && (embedPickerOpen = true)"
                      />
                      <button class="btn model-fetch-btn" :disabled="modelsBusy === 'embedding'" @click="fetchModels('embedding')">
                        {{ modelsBusy === "embedding" ? "获取中…" : "获取列表" }}
                      </button>
                    </div>
                    <div v-if="embedPickerOpen && embedModelOptions.length" class="model-panel">
                      <div class="model-panel-head">
                        {{ embedFiltered.length }} / {{ embedModelOptions.length }} 个模型，输入可过滤
                      </div>
                      <div class="model-list">
                        <button
                          v-for="id in embedFiltered"
                          :key="id"
                          type="button"
                          class="model-option"
                          :title="id"
                          @mousedown.prevent="selectModel('embedding', id)"
                        >
                          {{ id }}
                        </button>
                        <p v-if="!embedFiltered.length" class="model-empty">
                          没有匹配「{{ embedForm.model }}」的模型
                        </p>
                      </div>
                    </div>
                  </div>
                </div>
              </div>


              <div class="ai-actions">
                <button class="btn sm" :disabled="aiBusy" @click="testChannel('embedding')">
                  测试连接
                </button>
                <button class="btn primary sm" :disabled="aiBusy" @click="saveChannel('embedding')">
                  保存
                </button>
              </div>

              <p
                v-if="embedTestMsg"
                class="ai-result"
                :class="{ bad: !embedTestMsg.ok }"
              >
                <span v-if="embedTestMsg.ok" class="dot on" />
                <span class="ai-result-text">{{ embedTestMsg.text }}</span>
              </p>
            </div>
          </div>
        </details>

        <div class="hr" />

        <div class="item">
          <div class="item-main">
            <div class="item-label">重建语义索引</div>
            <div class="item-hint">
              给全部日记 / 经验 / 知识重算向量。只有换过向量模型或重建过向量库后才需要，资产多时要等一会
            </div>
          </div>
          <button class="link-btn" :disabled="reindexing" @click="reindex">
            {{ reindexing ? "重建中…" : "重建" }}
          </button>
        </div>

        <div class="hr" />

        <div class="item">
          <div class="item-main">
            <div class="item-label">清空本地设置</div>
            <div class="item-hint">
              只清浏览器里的会话与偏好，不会删除后端数据，也不会动 Obsidian 里的 Markdown 文件
            </div>
          </div>
          <button class="link-btn danger" @click="clearAll">清空</button>
        </div>

      </section>
    </div>

    <ModalDialog v-model="connectOpen" :title="connectTitle" width="520px">
      <div class="stack" style="gap: 12px">
        <!-- 同机：后端已经把插件和配置都写好了，只剩重载 -->
        <template v-if="connectStep === 'installed'">
          <p class="small" style="margin: 0">
            插件已写入 <b>{{ connectVaultName || "当前 Vault" }}</b>，连接配置也一并填好了。
          </p>
          <p class="small" style="margin: 0">
            现在只需重载 Obsidian：按 <b>Ctrl+P</b> 搜
            <b>Reload app without saving</b>，或直接重启它。
          </p>
          <button class="btn primary block" @click="openConnectedVault">打开 Obsidian</button>
          <p class="small faint" style="margin: 0">
            如果打开后提示「受限模式」，去 设置 → 第三方插件 关掉它，确认 MemoAgent 处于启用状态。
            之后回来点「一键导入 Obsidian」即可。
          </p>
        </template>

        <!-- 云端：服务器碰不到你的磁盘，插件得手动放一次 -->
        <template v-else-if="connectStep === 'manual'">
          <p class="small" style="margin: 0">1. 下载插件包，解压后得到一个 <b>memoagent</b> 文件夹。</p>
          <a class="btn sm block" :href="PLUGIN_PACKAGE_URL" download>下载插件包</a>
          <p class="small" style="margin: 0">
            2. 把它整个放进 <code>&lt;你的 Vault&gt;/.obsidian/plugins/</code>，重载 Obsidian，
            并在「第三方插件」里启用它。
          </p>
          <p class="small" style="margin: 0">3. 回来点下面的按钮，Obsidian 会自动连上。</p>
          <button class="btn primary block" :disabled="pairBusy" @click="startManualConnect">
            我已放好，继续
          </button>
        </template>

        <!-- 云端第 3 步：一条 obsidian:// 链接，点了就配对 -->
        <template v-else>
          <a class="btn primary block" :href="manualLink">在 Obsidian 中完成连接</a>
          <p class="small faint" style="margin: 0">
            浏览器会问「是否允许此网站打开 Obsidian」，选允许即可。链接{{ pairRemainText }}。
          </p>
          <details>
            <summary class="small faint" style="cursor: pointer">点了没反应？手动填码</summary>
            <div class="stack" style="gap: 8px; margin-top: 8px">
              <div
                style="
                  font-family: var(--mono);
                  font-size: 26px;
                  letter-spacing: 8px;
                  font-weight: 700;
                  text-align: center;
                  padding: 12px 0 12px 8px;
                  background: var(--surface-2);
                  border-radius: var(--radius);
                "
              >
                {{ pairCode || "……" }}
              </div>
              <p class="small faint" style="margin: 0">
                打开 Obsidian → 设置 → MemoAgent，把上面的码填进「连接状态」，点「连接」。
              </p>
              <button class="btn sm" :disabled="pairBusy" @click="refreshPairCode">换一个码</button>
            </div>
          </details>
        </template>
      </div>
      <template #foot>
        <button class="btn" @click="connectOpen = false">关闭</button>
      </template>
    </ModalDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import ModalDialog from "@/components/base/ModalDialog.vue";
import { fetchReindexStatus, reindexVector } from "@/api/vector";
import { errorMessage } from "@/api/http";
import {
  getAiSettings,
  saveAiSettings,
  testAiSettings,
  listAiModels,
  type AiModelSettings,
  type AiSettingsStatus,
} from "@/api/settings";
import { downloadObsidianZip, fetchObsidianPreview, type ObsidianPreview } from "@/api/obsidian";
import { useLibraryStore } from "@/stores/library";
import { useUiStore } from "@/stores/ui";
import {
  installObsidianPlugin,
  PLUGIN_PACKAGE_URL,
  pairLink,
  createImportTask,
  createPairCode,
  fetchPluginStatus,
  isFinished,
  subscribeImportTask,
  type ImportTask,
  type PluginStatus,
} from "@/api/obsidianImport";

const ui = useUiStore();
const library = useLibraryStore();

const stats = computed(() => library.stats);

const obsidian = ref<ObsidianPreview>({ diaries: 0, experiences: 0, knowledge: 0, total: 0 });
const obsidianBusy = ref(false);
const obsidianError = ref("");

/* ---- 设备能力：浏览器探测不到本机是否装了 Obsidian（沙箱限制），----
 * 只能退而求其次按「触屏 / 窄屏」判定移动端：这类设备上写盘动作
 * （连插件、直写 Vault）都不在本机发生，导出入口要换位成 Markdown 包下载。 */
const mobileQuery = window.matchMedia("(pointer: coarse), (max-width: 768px)");
const isMobile = ref(mobileQuery.matches);
const onMobileChange = (event: MediaQueryListEvent) => {
  isMobile.value = event.matches;
};
mobileQuery.addEventListener("change", onMobileChange);
onBeforeUnmount(() => mobileQuery.removeEventListener("change", onMobileChange));

/** 数据区「最近更新」：三类资产里最新的一个时间 */
const lastUpdatedText = computed(() => {
  const stamps: number[] = [];
  const push = (value?: string) => {
    if (!value) return;
    const time = new Date(value).getTime();
    if (!Number.isNaN(time)) stamps.push(time);
  };
  library.diaries.forEach((row) => {
    push(row.createdAt);
    push(row.date);
  });
  library.experiences.forEach((row) => push(row.createdAt));
  library.knowledge.forEach((row) => push(row.updatedAt));
  if (!stamps.length) return "暂无记录";
  const latest = new Date(Math.max(...stamps));
  const today = new Date();
  if (latest.toDateString() === today.toDateString()) return formatClock(latest);
  return `${latest.getMonth() + 1} 月 ${latest.getDate()} 日`;
});

function formatClock(date: Date) {
  return `今天 ${String(date.getHours()).padStart(2, "0")}:${String(date.getMinutes()).padStart(2, "0")}`;
}

/* ---- 最近一次同步：存在本机，换设备就重新算 ---- */

const LAST_SYNC_KEY = "memoagent:obsidian-last-sync";

interface LastSync {
  at: string;
  success: number;
}

const lastSync = ref<LastSync | null>(readLastSync());

function readLastSync(): LastSync | null {
  try {
    const raw = localStorage.getItem(LAST_SYNC_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as LastSync;
    return parsed?.at ? parsed : null;
  } catch {
    return null;
  }
}

function rememberSync(current: ImportTask) {
  const record: LastSync = { at: new Date().toISOString(), success: current.successCount };
  lastSync.value = record;
  try {
    localStorage.setItem(LAST_SYNC_KEY, JSON.stringify(record));
  } catch {
    // 隐私模式下写不进去，只影响这一行提示
  }
}

function formatSyncTime(iso: string) {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "未知时间";
  const clock = `${String(date.getHours()).padStart(2, "0")}:${String(date.getMinutes()).padStart(2, "0")}`;
  if (date.toDateString() === new Date().toDateString()) return `今天 ${clock}`;
  return `${date.getMonth() + 1} 月 ${date.getDate()} 日 ${clock}`;
}

/* ---- Obsidian 接入：本地由后端直接装，云端走「下载包 + 一条链接」 ---- */

const plugin = ref<PluginStatus>({ paired: false });

const connectOpen = ref(false);
/** installed = 后端已写进本机 Vault；manual = 服务器碰不到你的磁盘，得手动放插件；link = 生成连接链接 */
const connectStep = ref<"installed" | "manual" | "link">("manual");
const connectVaultName = ref("");
const installing = ref(false);

const pairBusy = ref(false);
const pairCode = ref("");
const pairSecondsLeft = ref(0);
const importing = ref(false);
const task = ref<ImportTask | null>(null);

const connectTitle = computed(() =>
  connectStep.value === "installed" ? "插件已装好" : "连接 Obsidian",
);

/** obsidian:// 链接交给插件自己解析，用户不用手抄 6 位码 */
const manualLink = computed(() => (pairCode.value ? pairLink(pairCode.value) : "#"));

let pairPoll: number | undefined;
let pairTick: number | undefined;
let streamClose: (() => void) | null = null;
let offlineTimer: number | undefined;
let statusTimer: number | undefined;

/** 插件平时挂着长连接（20 秒一轮），超过 3 分钟没有任何心跳就认为 Obsidian 没开 */
const pluginOnline = computed(() => {
  if (!plugin.value.lastActiveAt) return false;
  return Date.now() - new Date(plugin.value.lastActiveAt).getTime() < 180_000;
});

const idleText = computed(() => {
  const stamp = plugin.value.lastActiveAt;
  if (!stamp) return "未知";
  const diff = Date.now() - new Date(stamp).getTime();
  const minutes = Math.round(diff / 60_000);
  if (minutes < 1) return "刚刚";
  if (minutes < 60) return `${minutes} 分钟前`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} 小时前`;
  return `${Math.round(hours / 24)} 天前`;
});

/** 状态只留一份语义：标题说「连没连上」，说明说「绑的是哪个库」。
 * 只在桌面端渲染——移动端整个 Obsidian 交互区都不出现，不存在「已连接桌面端」这种含混表述。 */
const obsidianStatus = computed(() => {
  const current = plugin.value;
  if (!current.paired) {
    return {
      tone: "off",
      label: "未连接",
      hint: "连一次之后，这个按钮就会直接写进你的 Vault。",
    };
  }
  if (!current.lastActiveAt) {
    return {
      tone: "wait",
      label: "已连接",
      hint: `${current.vaultName || "Vault"} 等 Obsidian 重载后生效`,
    };
  }
  if (pluginOnline.value) {
    return { tone: "on", label: "已连接", hint: `${current.vaultName} 在线` };
  }
  return {
    tone: "idle",
    label: "未响应",
    hint: `${current.vaultName} 上次响应 ${idleText.value}`,
  };
});

const progressPercent = computed(() => {
  const current = task.value;
  if (!current || !current.total) return 0;
  return Math.min(100, Math.round((current.processed / current.total) * 100));
});

const taskFailed = computed(
  () => task.value?.status === "FAILED" || task.value?.status === "PARTIAL_FAILED",
);

const importButtonText = computed(() => {
  const current = task.value;
  if (!importing.value) return "一键导入 Obsidian";
  if (current && current.status === "RUNNING") {
    return `正在导入 ${current.processed} / ${current.total}`;
  }
  return "正在等待 Obsidian…";
});

const taskText = computed(() => {
  const current = task.value;
  if (!current) return "";
  switch (current.status) {
    case "PENDING":
      return `已创建任务（${current.total} 篇），正在等待 Obsidian 响应…`;
    case "RUNNING":
      return `正在导入 ${current.processed} / ${current.total}`;
    case "COMPLETED":
      return `导入完成：成功 ${current.successCount}，跳过 ${current.skippedCount}`;
    case "PARTIAL_FAILED":
      return `导入完成，但有 ${current.failedCount + current.conflictCount} 个文件没成功（成功 ${current.successCount}，跳过 ${current.skippedCount}）`;
    case "FAILED":
      return `导入失败：${current.failedCount} 个文件全部失败`;
    case "EXPIRED":
      return "任务已过期，请重新点击导入";
    case "SUPERSEDED":
      return "这个任务已被新的导入请求替代";
    default:
      return current.status;
  }
});

const pairRemainText = computed(() => {
  if (pairSecondsLeft.value <= 0) return "配对码已过期，请点「换一个码」";
  const minutes = Math.floor(pairSecondsLeft.value / 60);
  const seconds = String(pairSecondsLeft.value % 60).padStart(2, "0");
  return `${minutes}:${seconds} 内有效`;
});

async function loadPluginStatus() {
  try {
    plugin.value = await fetchPluginStatus();
  } catch {
    plugin.value = { paired: false };
  }
}

function stopPairTimers() {
  if (pairPoll !== undefined) {
    clearInterval(pairPoll);
    pairPoll = undefined;
  }
  if (pairTick !== undefined) {
    clearInterval(pairTick);
    pairTick = undefined;
  }
}

async function refreshPairCode() {
  pairBusy.value = true;
  try {
    const issued = await createPairCode();
    pairCode.value = issued.code;
    pairSecondsLeft.value = issued.expiresInSeconds;
  } catch (error) {
    ui.toast(errorMessage(error, "生成配对码失败"), "error");
  } finally {
    pairBusy.value = false;
  }
}

/**
 * 连接 Obsidian 的唯一入口。
 *
 * 先让后端试着自己装（后端与 Obsidian 同机时可行，插件文件与 token 一并写好）；
 * 装不上就降级成「下载包 + 一条 obsidian:// 链接」——两条路的终点是同一份插件配置，
 * 所以用户看到的后续行为完全一致。
 */
async function connectObsidian() {
  if (installing.value) return;
  installing.value = true;
  connectOpen.value = true;
  connectStep.value = "manual";
  try {
    const result = await installObsidianPlugin();
    if (result.installed) {
      connectVaultName.value = result.vaultName || "";
      connectStep.value = "installed";
      // 先把界面切到「已连接」：token 已经落库，但 Obsidian 还没重载，所以显示「离线」
      plugin.value = {
        paired: true,
        installationId: result.installationId,
        vaultName: result.vaultName,
      };
      return;
    }
    connectStep.value = "manual";
  } catch {
    // 云端部署最常见的「失败」就是服务器上没有 obsidian.json，直接走手动路径
    connectStep.value = "manual";
  } finally {
    installing.value = false;
  }
}

/** 云端路径：用户把插件放好之后，生成一次性配对码并给出连接链接 */
async function startManualConnect() {
  await refreshPairCode();
  connectStep.value = "link";
  startPairTimers();
}

function startPairTimers() {
  stopPairTimers();
  pairTick = window.setInterval(() => {
    if (pairSecondsLeft.value > 0) pairSecondsLeft.value -= 1;
  }, 1000);
  // 插件一配对成功就自动关窗，用户不需要自己判断「好了没」
  pairPoll = window.setInterval(async () => {
    const status = await fetchPluginStatus().catch(() => null);
    if (status?.paired) {
      plugin.value = status;
      stopPairTimers();
      connectOpen.value = false;
      ui.toast(`已连接 Obsidian：${status.vaultName}`);
    }
  }, 2000);
}

function openConnectedVault() {
  const vault = connectVaultName.value;
  window.location.href = vault
    ? `obsidian://open?vault=${encodeURIComponent(vault)}`
    : "obsidian://open";
}

function closeStream() {
  streamClose?.();
  streamClose = null;
  if (offlineTimer !== undefined) {
    clearTimeout(offlineTimer);
    offlineTimer = undefined;
  }
}

function toastForTask(current: ImportTask) {
  if (current.status === "COMPLETED") {
    ui.toast(
      current.skippedCount > 0
        ? `导入完成：写入 ${current.successCount} 篇，跳过 ${current.skippedCount} 篇未变化`
        : `导入完成：写入 ${current.successCount} 篇`,
    );
  } else if (current.status === "PARTIAL_FAILED") {
    ui.toast(`导入完成，${current.failedCount + current.conflictCount} 个文件未成功`, "error");
  } else if (current.status === "FAILED") {
    ui.toast("导入失败，请查看失败明细", "error");
  } else if (current.status === "EXPIRED") {
    ui.toast("任务已过期，请重新导入", "error");
  }
  if (current.successCount > 0) {
    rememberSync(current);
    library.refreshDiaries();
    library.refreshExperiences();
    library.refreshKnowledge();
  }
}

/**
 * 用官方 obsidian://open 把 Obsidian 唤到前台：已开着就切窗口，没开则启动。
 * 浏览器会弹一次「是否允许此网站打开 Obsidian」，用户点取消也不影响——
 * 插件平时挂着长轮询，任务建好后会被立即唤醒并领走，唤醒只是让窗口先到前台、更有反馈。
 */
function wakeObsidian() {
  const vault = plugin.value.vaultName;
  if (!vault) return;
  window.location.href = `obsidian://open?vault=${encodeURIComponent(vault)}`;
}

async function startPluginImport() {
  importing.value = true;
  closeStream();
  try {
    const created = await createImportTask();
    task.value = created;
    wakeObsidian();
    streamClose = subscribeImportTask(created.taskId, (next) => {
      task.value = next;
      if (!isFinished(next.status)) {
        // 30 秒超时后按钮已复原；插件这时才上线的话，把界面拉回「正在导入」
        importing.value = true;
      }
      if (next.status === "RUNNING" && offlineTimer !== undefined) {
        clearTimeout(offlineTimer);
        offlineTimer = undefined;
      }
      if (isFinished(next.status)) {
        closeStream();
        importing.value = false;
        toastForTask(next);
      }
    });
    // 30 秒没有插件接手，多半是 Obsidian 没开。不取消任务：插件上线后会继续领
    offlineTimer = window.setTimeout(() => {
      if (task.value?.status === "PENDING") {
        importing.value = false;
        ui.toast("没等到 Obsidian 响应，请确认它已打开并启用了插件；任务会在插件上线后自动继续", "error");
      }
    }, 30_000);
  } catch (error) {
    importing.value = false;
    ui.toast(errorMessage(error, "创建导入任务失败"), "error");
  }
}

onBeforeUnmount(() => {
  closeStream();
  stopPairTimers();
  if (statusTimer !== undefined) {
    clearInterval(statusTimer);
    statusTimer = undefined;
  }
  if (reindexTimer !== undefined) {
    clearInterval(reindexTimer);
    reindexTimer = undefined;
  }
});

onMounted(() => {
  loadObsidian();
  loadPluginStatus();
  void loadAiSettings();
  // 上次离开页面时若有重建在跑，进页就把按钮锁回「重建中…」
  void refreshReindexStatus();
  // 重载 Obsidian 后插件才开始心跳，这里轻量探一次就能把「离线」翻成「在线」
  statusTimer = window.setInterval(() => {
    if (plugin.value.paired && !pluginOnline.value) void loadPluginStatus();
  }, 10_000);
});

async function loadObsidian() {
  try {
    obsidian.value = await fetchObsidianPreview();
    obsidianError.value = "";
  } catch (error) {
    obsidianError.value = errorMessage(error, "无法读取导出统计，请确认后端已重启");
  }
}

async function exportObsidianZip() {
  obsidianBusy.value = true;
  try {
    const result = await downloadObsidianZip();
    ui.toast(`已导出 ${Math.max(1, Math.round(result.bytes / 1024))} KB`);
  } catch (error) {
    ui.toast(errorMessage(error, "导出失败"), "error");
  } finally {
    obsidianBusy.value = false;
  }
}

/**
 * 重建已异步化（2026-12-03）：提交后立即返回，进度实时显示在右上角待办铃铛，
 * 完成时全局 toast。这里只负责把按钮锁到「重建中…」，后台每 5 秒查一次状态，
 * 跑完就解锁——不在这页做进度条，避免和铃铛重复展示。
 */
const reindexing = ref(false);
let reindexTimer: ReturnType<typeof setInterval> | undefined;

async function refreshReindexStatus() {
  try {
    const status = await fetchReindexStatus();
    setReindexing(status.phase === "running");
  } catch {
    // 状态查询失败不影响页面其他功能，按钮保持现状
  }
}

function setReindexing(running: boolean) {
  reindexing.value = running;
  if (running && reindexTimer === undefined) {
    reindexTimer = setInterval(() => void refreshReindexStatus(), 5_000);
  }
  if (!running && reindexTimer !== undefined) {
    clearInterval(reindexTimer);
    reindexTimer = undefined;
  }
}

async function reindex() {
  if (reindexing.value) return;
  const ok = window.confirm(
    "确定要重建语义索引吗？\n\n会给全部资产重新计算向量，期间搜索结果可能不完整。不会改动任何内容数据。",
  );
  if (!ok) return;
  try {
    const status = await reindexVector();
    if (status.phase === "unavailable") {
      ui.toast(status.message || "向量库未启用，无法重建", "warn");
      return;
    }
    if (status.accepted === false) {
      // 已在进行中：进入锁定状态等它跑完
      setReindexing(true);
      ui.toast(status.message || "重建已在进行中", "warn");
      return;
    }
    setReindexing(true);
    ui.toast("已开始重建，进度见右上角待办通知");
  } catch (error) {
    ui.toast(errorMessage(error, "重建提交失败，请确认后端是否正常"), "error");
  }
}

/* ---- AI 模型接入：对话 / 向量两条通道 ---- */

const aiStatus = ref<AiSettingsStatus | null>(null);
const aiBusy = ref(false);
const chatForm = ref({ provider: "openai", baseUrl: "", apiKey: "", model: "", temperature: "" });
const embedForm = ref({ provider: "openai", baseUrl: "", apiKey: "", model: "" });
const chatTestMsg = ref<{ text: string; ok: boolean } | null>(null);
const embedTestMsg = ref<{ text: string; ok: boolean } | null>(null);

/** 模型选择：拉取 /v1/models 后展示可滚动可过滤的自定义下拉（datalist 装不下几百个模型）。 */
const modelsBusy = ref<"" | "chat" | "embedding">("");
const chatModelOptions = ref<string[]>([]);
const embedModelOptions = ref<string[]>([]);
const chatPickerOpen = ref(false);
const embedPickerOpen = ref(false);
const chatPickerRef = ref<HTMLElement | null>(null);
const embedPickerRef = ref<HTMLElement | null>(null);

/** 输入框当前文本就是过滤词，列表随输入实时收窄。 */
const chatFiltered = computed(() => filterModels(chatModelOptions.value, chatForm.value.model));
const embedFiltered = computed(() => filterModels(embedModelOptions.value, embedForm.value.model));

function filterModels(ids: string[], query: string): string[] {
  const keyword = query.trim().toLowerCase();
  if (!keyword) return ids;
  return ids.filter((id) => id.toLowerCase().includes(keyword));
}

function selectModel(target: "chat" | "embedding", id: string) {
  if (target === "chat") {
    chatForm.value.model = id;
    chatPickerOpen.value = false;
  } else {
    embedForm.value.model = id;
    embedPickerOpen.value = false;
  }
}

/** 点面板外面收起下拉。 */
function onDocMouseDown(event: MouseEvent) {
  const target = event.target as Node;
  if (chatPickerRef.value && !chatPickerRef.value.contains(target)) chatPickerOpen.value = false;
  if (embedPickerRef.value && !embedPickerRef.value.contains(target)) embedPickerOpen.value = false;
}

onMounted(() => document.addEventListener("mousedown", onDocMouseDown));
onBeforeUnmount(() => document.removeEventListener("mousedown", onDocMouseDown));

const chatStatus = computed(() => aiChannelStatus("chat"));
const embedStatus = computed(() => aiChannelStatus("embedding"));

const aiFoldHint = computed(() => {
  const chat = aiStatus.value?.chat.configured;
  const embed = aiStatus.value?.embedding.configured;
  if (chat && embed) {
    return `对话 ${aiStatus.value?.chat.model}  向量 ${aiStatus.value?.embedding.model}`;
  }
  if (chat) return "对话已接入  向量未接入";
  if (embed) return "向量已接入  对话未接入";
  return "对话与向量模型都未接入";
});

function aiChannelStatus(target: "chat" | "embedding") {
  const status = aiStatus.value?.[target];
  if (!status?.configured) {
    return {
      tone: "off",
      hint:
        target === "chat"
          ? "选接口形式，填地址、密钥和模型名；本机 Ollama 也走 OpenAI 兼容协议"
          : "语义检索用的向量化模型，换模型需注意维度",
    };
  }
  // 已接入时不显示连接详情，保持页面安静；接入状态由指示灯表达
  return { tone: "on", hint: "" };
}

const chatKeyPlaceholder = computed(() =>
  aiStatus.value?.chat.configured ? "已保存" : "sk-…（Ollama 填任意占位）",
);

const embedKeyPlaceholder = computed(() =>
  aiStatus.value?.embedding.configured ? "已保存" : "sk-…（Ollama 填任意占位）",
);

/** 回填表单：密钥不回填明文（留空 = 保存时沿用旧值） */
async function loadAiSettings() {
  try {
    const status = await getAiSettings();
    aiStatus.value = status;
    if (status.chat.configured) {
      chatForm.value = {
        provider: status.chat.provider || "openai",
        baseUrl: status.chat.baseUrl || "",
        apiKey: "",
        model: status.chat.model || "",
        temperature: status.chat.temperature != null ? String(status.chat.temperature) : "",
      };
    }
    if (status.embedding.configured) {
      embedForm.value = {
        provider: status.embedding.provider || "openai",
        baseUrl: status.embedding.baseUrl || "",
        apiKey: "",
        model: status.embedding.model || "",
      };
    }
  } catch {
    // 状态拿不到就按未接入显示，用户仍可以填表单
  }
}

/** 组请求体。空密钥原样传——后端语义是「空串沿用已保存的旧值」。 */
function buildForm(target: "chat" | "embedding"): AiModelSettings {
  if (target === "chat") {
    const temperature = chatForm.value.temperature.trim();
    return {
      provider: chatForm.value.provider === "anthropic" ? "anthropic" : "openai",
      baseUrl: chatForm.value.baseUrl.trim(),
      apiKey: chatForm.value.apiKey,
      model: chatForm.value.model.trim(),
      temperature: temperature === "" ? null : Number(temperature),
    };
  }
  return {
    provider: "openai",
    baseUrl: embedForm.value.baseUrl.trim(),
    apiKey: embedForm.value.apiKey,
    model: embedForm.value.model.trim(),
  };
}

function formError(target: "chat" | "embedding"): string {
  const form = target === "chat" ? chatForm.value : embedForm.value;
  if (!form.baseUrl.trim()) return "请填写接口地址";
  if (!form.model.trim()) return "请填写模型名称";
  if (!form.apiKey && !aiStatus.value?.[target].configured) {
    return "请填写 API Key（首次接入必填）";
  }
  if (target === "chat" && chatForm.value.temperature.trim()) {
    const value = Number(chatForm.value.temperature);
    const max = chatForm.value.provider === "anthropic" ? 1 : 2;
    if (Number.isNaN(value) || value < 0 || value > max) return `温度取值范围是 0 ~ ${max}`;
  }
  return "";
}

/** 从已填连接拉取 /v1/models，成功后展开可过滤的模型下拉。
 *  只校验地址与密钥——模型名正是要获取的东西，不能反过来要求先填。 */
async function fetchModels(target: "chat" | "embedding") {
  const form = target === "chat" ? chatForm.value : embedForm.value;
  if (!form.baseUrl.trim()) {
    setTestMsg(target, "请先填写接口地址", false);
    return;
  }
  if (!form.apiKey && !aiStatus.value?.[target].configured) {
    setTestMsg(target, "请填写 API Key（首次接入必填）", false);
    return;
  }
  modelsBusy.value = target;
  try {
    const form = buildForm(target);
    const ids =
      target === "chat"
        ? await listAiModels({ chat: form })
        : await listAiModels({ embedding: form });
    if (target === "chat") {
      chatModelOptions.value = ids;
      chatPickerOpen.value = true;
    } else {
      embedModelOptions.value = ids;
      embedPickerOpen.value = true;
    }
    setTestMsg(target, `已获取 ${ids.length} 个模型，点击即可选用，输入文字可过滤`, true);
  } catch (error) {
    setTestMsg(target, errorMessage(error, "获取模型列表失败"), false);
  } finally {
    modelsBusy.value = "";
  }
}

async function testChannel(target: "chat" | "embedding") {
  const problem = formError(target);
  if (problem) {
    setTestMsg(target, problem, false);
    return;
  }
  aiBusy.value = true;
  try {
    const form = buildForm(target);
    const result =
      target === "chat"
        ? await testAiSettings({ chat: form })
        : await testAiSettings({ embedding: form });
    if (target === "chat") {
      setTestMsg(target, `连接成功，模型回应：「${result.chatReply}」`, true);
    } else {
      const dims = result.dimensions;
      const expected = aiStatus.value?.embedding.vectorDimensions ?? 1024;
      setTestMsg(
        target,
        dims === expected
          ? `连接成功，输出 ${dims} 维，与向量库一致`
          : `连接成功，输出 ${dims} 维——与向量库的 ${expected} 维不一致，保存前请知悉`,
        dims === expected,
      );
    }
  } catch (error) {
    setTestMsg(target, errorMessage(error, "连接失败"), false);
  } finally {
    aiBusy.value = false;
  }
}

async function saveChannel(target: "chat" | "embedding") {
  const problem = formError(target);
  if (problem) {
    setTestMsg(target, problem, false);
    return;
  }
  aiBusy.value = true;
  try {
    const form = buildForm(target);
    aiStatus.value =
      target === "chat"
        ? await saveAiSettings({ chat: form })
        : await saveAiSettings({ embedding: form });
    setTestMsg(target, "已保存并立即生效", true);
    ui.toast(target === "chat" ? "对话模型已接入，立即生效" : "向量模型已接入，立即生效");
  } catch (error) {
    setTestMsg(target, errorMessage(error, "保存失败"), false);
  } finally {
    aiBusy.value = false;
  }
}

function clearAll() {
  const ok = window.confirm(
    "确定要清除本地连接信息吗？\n\n这只会清空浏览器里的会话与偏好。不会删除 MemoAgent 后端的数据，也不会删除 Obsidian 中的 Markdown 文件。",
  );
  if (!ok) return;
  Object.keys(localStorage)
    .filter((key) => key.startsWith("memoagent:"))
    .forEach((key) => localStorage.removeItem(key));
  ui.toast("本地设置已清空，正在重新载入…");
  window.setTimeout(() => window.location.reload(), 600);
}

function setTestMsg(target: "chat" | "embedding", text: string | null, ok: boolean) {
  const message = text === null ? null : { text, ok };
  if (target === "chat") chatTestMsg.value = message;
  else embedTestMsg.value = message;
}

</script>

<style scoped>
/* 单列、窄栏并整体居中：设置页读起来像文档，不像后台 */
.settings-page {
  max-width: 720px;
  margin: 0 auto;
  padding-top: 8px;
}

.sections {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.pane {
  padding: 16px 18px;
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  background: color-mix(in srgb, var(--surface) 55%, transparent);
}

.pane-quiet {
  background: transparent;
  border-color: var(--line);
}

.pane-title {
  margin: 0 0 14px;
  font-size: 13px;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--ink);
}

/* 设置项：左文右控件 */
.item {
  display: flex;
  align-items: flex-start;
  gap: 18px;
  justify-content: space-between;
}

.item-main {
  min-width: 0;
}

.item-label {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ink);
}

.item-hint {
  margin-top: 3px;
  font-size: 12px;
  line-height: 1.65;
  color: var(--faint);
}

.hr {
  height: 1px;
  margin: 14px 0;
  background: var(--line);
}

/* 数据：一行三个数，不做三个大黑盒 */
.stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 2px;
}

.stat-cell {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 2px 0;
}

.stat-cell b {
  font-size: 22px;
  font-weight: 600;
  letter-spacing: -0.02em;
  font-variant-numeric: tabular-nums;
}

.stat-cell span {
  font-size: 12px;
  color: var(--mute);
}

.pane-foot {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--faint);
}

.sep {
  margin: 0 6px;
  color: var(--line-1);
}

/* 状态点：一条语义，不再重复两遍 */
.status {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 14px;
}

.dot {
  width: 7px;
  height: 7px;
  margin-top: 6px;
  border-radius: 50%;
  background: var(--faint);
  flex: none;
}

.dot.on {
  background: var(--ok);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--ok) 16%, transparent);
}

.dot.wait,
.dot.idle {
  background: var(--warn);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--warn) 14%, transparent);
}

/* 主操作：整页唯一的重按钮 */
.action {
  margin-bottom: 4px;
}

.more {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}

.more > summary {
  font-size: 12px;
  color: var(--faint);
  cursor: pointer;
  list-style: none;
}

.more > summary::-webkit-details-marker {
  display: none;
}

.more > summary::before {
  content: "▸";
  display: inline-block;
  margin-right: 6px;
  transition: transform 0.16s ease;
}

.more[open] > summary::before {
  transform: rotate(90deg);
}

.more > summary:hover {
  color: var(--mute);
}

/* 文字型操作：危险动作不该长得像普通按钮 */
.link-btn {
  flex: none;
  padding: 0;
  border: 0;
  background: none;
  color: var(--mute);
  font-size: 12px;
  cursor: pointer;
  transition: color 0.14s ease;
}

.link-btn:hover {
  color: var(--ink);
}

.link-btn.danger {
  color: color-mix(in srgb, var(--danger) 78%, transparent);
}

.link-btn.danger:hover {
  color: var(--danger);
}

/* ---- AI 模型折叠块（高级栏第一行） ---- */

/* 折叠头：状态点 + 标题摘要 + 旋转箭头，点击整行展开/收起 */
.ai-fold > summary {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  cursor: pointer;
  list-style: none;
  border-radius: var(--radius);
  transition: background 0.14s ease;
}

.ai-fold > summary::-webkit-details-marker {
  display: none;
}

.ai-fold > summary .item-main {
  flex: 1;
  min-width: 0;
}

.ai-fold > summary:hover .item-label {
  color: var(--ink);
}

.fold-arrow {
  flex: none;
  margin-top: 3px;
  color: var(--faint);
  font-size: 12px;
  transition: transform 0.16s ease;
}

.ai-fold[open] > summary .fold-arrow {
  transform: rotate(90deg);
}

.fold-body {
  padding-top: 14px;
  display: flex;
  flex-direction: column;
}

/* 模型名称占满整行：输入框 + 获取列表按钮 */
.field-wide {
  grid-column: 1 / -1;
}

.model-row {
  display: flex;
  align-items: stretch;
  gap: 8px;
}

.model-row .input {
  flex: 1;
  min-width: 0;
}

/* 「获取列表」与输入框等高：按钮自身 padding 归零，由拉伸撑起 */
.model-fetch-btn {
  flex: none;
  padding: 0 14px;
  white-space: nowrap;
}

.model-picker {
  position: relative;
}

/* 自定义模型下拉：可滚动看全列表，样式走项目变量（暗色主题一致） */
.model-panel {
  position: absolute;
  top: calc(100% + 4px);
  left: 0;
  right: 0;
  z-index: 30;
  border: 1px solid var(--line-2);
  border-radius: 6px;
  background: var(--paper-2);
  box-shadow: var(--shadow);
  overflow: hidden;
}

.model-panel-head {
  padding: 6px 12px;
  font-size: 11.5px;
  color: var(--faint);
  border-bottom: 1px solid var(--line);
}

.model-list {
  max-height: 240px;
  overflow-y: auto;
  padding: 4px;
}

.model-option {
  display: block;
  width: 100%;
  padding: 6px 10px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: var(--ink-2);
  font-size: 12.5px;
  text-align: left;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  cursor: pointer;
}

.model-option:hover {
  background: color-mix(in srgb, var(--accent) 10%, transparent);
  color: var(--ink);
}

.model-empty {
  margin: 0;
  padding: 10px 12px;
  font-size: 12px;
  color: var(--faint);
}

/* 温度等高级选项：默认收起，弱化文字样式（同「其他导入方式」的折叠） */
.ai-advanced {
  margin-top: 2px;
}

.ai-advanced > summary {
  font-size: 12px;
  color: var(--faint);
  cursor: pointer;
  list-style: none;
}

.ai-advanced > summary::-webkit-details-marker {
  display: none;
}

.ai-advanced > summary::before {
  content: "▸";
  display: inline-block;
  margin-right: 6px;
  transition: transform 0.16s ease;
}

.ai-advanced[open] > summary::before {
  transform: rotate(90deg);
}

.ai-advanced > summary:hover {
  color: var(--mute);
}

/* ---- AI 模型面板 ---- */
.ai-block {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

/* 通道小节头：指示灯 + 标题一行 */
.ai-channel {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ai-channel .dot {
  margin-top: 0;
}

.ai-channel-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ink);
}

.ai-channel-hint {
  margin: -6px 0 0 15px;
  font-size: 12px;
  line-height: 1.65;
  color: var(--faint);
}

/* 弱化说明：无边框无背景，同 item-hint 语言 */
.ai-note {
  margin: 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--faint);
}

.ai-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px 14px;
}

@media (max-width: 640px) {
  .ai-form {
    grid-template-columns: 1fr;
  }
}

.ai-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

/* 试连 / 保存的结果：绿点 = 测通，红字 = 失败；错误详情可能多行，点对齐首行 */
.ai-result {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--mute);
  word-break: break-all;
}

.ai-result.bad {
  color: var(--danger);
}

/* 维度约束说明：常驻提示，用弱化底色与正文区分 */
.ai-note {
  margin: 0;
  padding: 8px 11px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--faint);
  background: color-mix(in srgb, var(--warn) 7%, transparent);
  border-radius: var(--radius);
}
</style>
