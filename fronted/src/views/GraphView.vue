<template>
  <div class="graph-page">
    <div ref="canvasHost" class="canvas-area" />

    <!-- 加载 / 错误态：图谱数据来自后端，失败时明确报错而不是显示空图 -->
    <div v-if="graphLoading" class="graph-note">图谱加载中…</div>
    <div v-else-if="graphError" class="graph-note error">
      <span>图谱加载失败：{{ graphError }}</span>
      <button type="button" class="btn sm" @click="loadGraph">重试</button>
    </div>

    <!-- 齿轮按钮 -->
    <button class="gear-btn" :class="{ on: settingsOpen }" title="设置" @click="settingsOpen = !settingsOpen">⚙</button>

    <!-- 浮动设置面板 -->
    <transition name="panel">
      <div v-if="settingsOpen" class="settings-panel">
        <div class="panel-tabs">
          <button v-for="tab in tabs" :key="tab.key" class="tab-btn" :class="{ active: activeTab === tab.key }" @click="activeTab = tab.key">{{ tab.label }}</button>
        </div>
        <div class="panel-body">
          <!-- Filters -->
          <template v-if="activeTab === 'filters'">
            <div class="ps">
              <label class="ps-label">搜索节点</label>
              <input v-model="searchQuery" class="input ps-input" placeholder="按标题匹配…" type="search" />
              <p v-if="searchQuery" class="ps-hint">匹配 <b>{{ searchHits }}</b> 个节点</p>
            </div>
            <div class="ps">
              <label class="ps-label">节点类型</label>
              <div class="ps-radios">
                <label class="ps-radio"><input v-model="typeFilter" type="radio" value="all" /><span>全部</span><span class="ps-count">{{ graphStatsAll.nodes }}</span></label>
                <label class="ps-radio"><input v-model="typeFilter" type="radio" value="diary" /><span class="dot" style="background:#4d9fff" /><span>日记</span><span class="ps-count">{{ graphStatsAll.byType.diary }}</span></label>
                <label class="ps-radio"><input v-model="typeFilter" type="radio" value="experience" /><span class="dot" style="background:#b07fff" /><span>经验</span><span class="ps-count">{{ graphStatsAll.byType.experience }}</span></label>
                <label class="ps-radio"><input v-model="typeFilter" type="radio" value="knowledge" /><span class="dot" style="background:#4fd1a5" /><span>知识</span><span class="ps-count">{{ graphStatsAll.byType.knowledge }}</span></label>
              </div>
            </div>
            <div class="ps">
              <label class="ps-label">关系类型</label>
              <div class="ps-checks">
                <label v-for="rel in edgeRelationTypes" :key="rel.value" class="ps-check">
                  <input type="checkbox" :value="rel.value" v-model="edgeFilter" />
                  <span>{{ rel.label }}</span>
                  <span class="ps-count">{{ rel.count }}</span>
                </label>
              </div>
            </div>
            <div class="ps">
              <label class="ps-label">领域</label>
              <div class="ps-list">
                <button class="ps-item" :class="{ on: !domain }" @click="domain = null">
                  <span class="dot" style="background:var(--ink)" /><span class="grow">全局</span>
                </button>
                <button v-for="item in domainOptions" :key="item.name" class="ps-item" :class="{ on: domain === item.name }" @click="domain = item.name">
                  <span class="dot" style="background:var(--mute)" /><span class="grow">{{ item.name }}</span><span class="ps-count">{{ item.count }}</span>
                </button>
              </div>
            </div>
            <div class="ps">
              <label class="ps-check"><input v-model="orphansOnly" type="checkbox" /><span>只显示孤立节点</span></label>
            </div>
          </template>

          <!-- Groups -->
          <template v-if="activeTab === 'groups'">
            <div class="ps">
              <label class="ps-check toggle-row"><input v-model="colorGroups" type="checkbox" /><span>启用 Color Groups</span></label>
              <p class="ps-hint">按节点类型低饱和着色，默认开启</p>
            </div>
            <div class="ps">
              <label class="ps-label">图例</label>
              <div class="legend">
                <div class="legend-row"><span class="ldot" style="background:#4d9fff" /><span>日记</span></div>
                <div class="legend-row"><span class="ldot" style="background:#b07fff" /><span>经验</span></div>
                <div class="legend-row"><span class="ldot" style="background:#4fd1a5" /><span>知识</span></div>
                <div class="legend-row"><span class="ldot" style="background:#cfcfcf" /><span>领域</span></div>
              </div>
            </div>
          </template>

          <!-- Display -->
          <template v-if="activeTab === 'display'">
            <div class="ps"><label class="ps-check toggle-row"><input v-model="display.showLabels" type="checkbox" /><span>显示标签</span></label></div>
            <div class="ps">
              <div class="range-row"><label class="ps-label grow">文本透明度</label><span class="range-val">{{ display.textOpacity.toFixed(2) }}</span></div>
              <input v-model.number="display.textOpacity" type="range" min="0" max="1" step="0.05" class="ps-range" />
            </div>
            <div class="ps">
              <div class="range-row"><label class="ps-label grow">节点大小</label><span class="range-val">{{ display.nodeScale.toFixed(1) }}×</span></div>
              <input v-model.number="display.nodeScale" type="range" min="0.5" max="2" step="0.1" class="ps-range" />
            </div>
            <div class="ps">
              <div class="range-row"><label class="ps-label grow">连线粗细</label><span class="range-val">{{ display.linkWidth.toFixed(1) }}</span></div>
              <input v-model.number="display.linkWidth" type="range" min="0.5" max="3" step="0.1" class="ps-range" />
            </div>
            <div class="ps">
              <button class="btn sm ghost full-w" @click="replayGrowth">▶ 播放生长动画</button>
            </div>
          </template>

          <!-- Forces -->
          <template v-if="activeTab === 'forces'">
            <div class="ps">
              <div class="range-row"><label class="ps-label grow">图谱向心力</label><span class="range-val">{{ forces.center }}</span></div>
              <input v-model.number="forces.center" type="range" min="0" max="200" step="5" class="ps-range" />
            </div>
            <div class="ps">
              <div class="range-row"><label class="ps-label grow">节点排斥力</label><span class="range-val">{{ forces.repulsion }}</span></div>
              <input v-model.number="forces.repulsion" type="range" min="0" max="50000" step="500" class="ps-range" />
            </div>
            <div class="ps">
              <div class="range-row"><label class="ps-label grow">连接吸引力</label><span class="range-val">{{ forces.attraction }}</span></div>
              <input v-model.number="forces.attraction" type="range" min="0" max="200" step="5" class="ps-range" />
            </div>
            <div class="ps">
              <div class="range-row"><label class="ps-label grow">连线长度</label><span class="range-val">{{ forces.linkLength }}</span></div>
              <input v-model.number="forces.linkLength" type="range" min="30" max="250" step="5" class="ps-range" />
            </div>
          </template>
        </div>
        <div class="panel-foot">
          <button type="button" class="btn sm ghost full-w" @click="resetSettings">恢复默认设置</button>
        </div>
      </div>
    </transition>

    <!-- 缩放按钮 -->
    <div class="zoom-float">
      <button class="zbtn" title="缩小" @click="zoomBy(0.85)">－</button>
      <button class="zbtn" title="放大" @click="zoomBy(1.18)">＋</button>
      <button class="zbtn" title="还原节点" @click="restoreNodes">⟲</button>
      <button class="zbtn" title="适配全图" @click="() => fitView()">⊡</button>
    </div>

    <!-- 状态栏 -->
    <div class="status-pill">
      <span v-if="isLocal" class="local-tag">局部图</span>
      <span><b>{{ liveStats.nodes }}</b> 个节点 <b>{{ liveStats.edges }}</b> 条连线</span>
      <template v-if="!isLocal">
        <span>日记 {{ graphStatsAll.byType.diary }}</span>
        <span>经验 {{ graphStatsAll.byType.experience }}</span>
        <span>知识 {{ graphStatsAll.byType.knowledge }}</span>
      </template>
      <template v-if="isLocal">
        <label class="depth-label">
          深度
          <select v-model.number="localDepth" class="depth-select" @change="reloadLocal">
            <option :value="1">1</option>
            <option :value="2">2</option>
            <option :value="3">3</option>
          </select>
        </label>
      </template>
    </div>

    <!-- 选中节点预览抽屉：相关引用同款——右侧滑入，预览数据 + 图内跳转 + 详情链接 -->
    <transition name="card">
      <aside
        v-if="selectedNode"
        ref="drawerEl"
        class="node-drawer"
        :class="{ 'settings-shift': settingsOpen }"
        tabindex="-1"
        :aria-label="`节点预览：${selectedNode.label}`"
      >
        <header class="drawer-head">
          <span class="ref-head-group">
            <span class="card-kind" :class="`kind-${selectedNode.type}`">{{ typeLabel[selectedNode.type] }}</span>
            <span v-if="selectedNode.domain" class="card-domain">{{ selectedNode.domain }}</span>
          </span>
          <button type="button" class="ref-close" aria-label="关闭" @click="closeDrawer">✕</button>
        </header>
        <div class="drawer-body">
          <transition name="swap" mode="out-in">
            <div :key="selectedNode.id" class="drawer-inner">
              <div class="drawer-title">{{ selectedNode.label }}</div>
              <p v-if="nodeSummary" class="drawer-summary">{{ nodeSummary }}</p>
              <!-- 正文区：骨架屏 → 内容 / 空态 / 失败提示，避免布局跳动 -->
              <div v-if="selectedNode.type !== 'domain'" class="drawer-content-group">
                <span class="drawer-eyebrow">正文</span>
                <div v-if="nodeDetailLoading" class="drawer-skeleton" aria-hidden="true">
                  <span class="sk-line w90" />
                  <span class="sk-line w75" />
                  <span class="sk-line w60" />
                </div>
                <p v-else-if="nodeContentError" class="drawer-fallback">
                  正文加载失败，已保留摘要，可稍后重试或前往详情查看。
                </p>
                <div v-else-if="nodeContent" class="drawer-content">{{ nodeContent }}</div>
                <p v-else class="drawer-fallback">暂无正文内容。</p>
              </div>
              <div class="drawer-meta">
                <span><b>{{ selectedNode.degree }}</b> 个连接</span>
                <span v-if="selectedNode.updatedAt">{{ relative(selectedNode.updatedAt) }} 更新</span>
              </div>
              <div class="drawer-links">
                <div class="drawer-links-title">关联节点 {{ neighbors.length }}</div>
                <template v-if="neighbors.length">
                  <button
                    v-for="item in neighbors"
                    :key="`${item.type}-${item.id}`"
                    type="button"
                    class="link-card"
                    :title="`在图中查看「${item.label}」`"
                    @click="selectNeighbor(item)"
                  >
                    <span class="link-rel">{{ item.rel }}</span>
                    <span class="link-label">{{ item.label }}</span>
                    <span class="link-arrow" aria-hidden="true">→</span>
                  </button>
                </template>
                <p v-else class="drawer-fallback">暂无关联节点。</p>
              </div>
            </div>
          </transition>
        </div>
        <footer class="drawer-foot">
          <button
            type="button"
            class="btn sm primary full-w drawer-cta"
            :disabled="selectedNode.type === 'domain'"
            @click="openNode(selectedNode)"
          >
            {{ selectedNode.type === "domain" ? "领域节点没有详情页" : "查看详情 →" }}
          </button>
        </footer>
      </aside>
    </transition>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useGraphEngine } from "@/composables/useGraphEngine";
import { fetchGraph, fetchLocalGraph } from "@/api/graph";
import { graphStats } from "@/lib/graphStats";
import { relative } from "@/lib/format";
import { useLibraryStore } from "@/stores/library";
import type { GraphData } from "@/types";
import type { GraphNodeInput, GraphEdgeInput, ForcesConfig, DisplayConfig } from "@/graph/GraphEngine";

const route = useRoute();
const router = useRouter();
const library = useLibraryStore();

/* ---- 判断全局/局部 ---- */
const isLocal = computed(() => route.name === "graph-local");
const localId = computed(() => (route.params.id as string) ?? "");
const localType = computed(() => {
  const value = route.query.type;
  return value === "diary" || value === "experience" || value === "knowledge" ? value : "diary";
});
const localDepth = ref(Number(route.query.depth) ?? 2);

// v2：力度模拟真正运行后，旧键下保存的力度值（滑块无效时期盲调的）会产生极差布局，作废重置
const SETTINGS_KEY = "memoagent:graph-settings:v2";
// 默认力度按「模拟真实运行」标定：
// center 20 → forceCenter strength 0.1（d3 常规值，聚而不挤）；
// repulsion 2000 → charge -2000，配合 distanceMax 200 提供局部扩散；
// attraction 80 → link strength 0.4；linkLength 130 保证节点间距大于节点半径。
const DEFAULT_FORCES: ForcesConfig = { center: 20, repulsion: 2000, attraction: 80, linkLength: 130 };
const DEFAULT_DISPLAY: DisplayConfig = { showLabels: true, textOpacity: 0.9, nodeScale: 1, linkWidth: 1 };

/** 旧版存档迁移：textOpacity 0.5 是旧引擎默认值，存量用户被动调暗过，视作未设置 */
function migrateDisplay(saved?: Partial<DisplayConfig>): DisplayConfig {
  const merged = { ...DEFAULT_DISPLAY, ...(saved ?? {}) };
  if (merged.textOpacity <= 0.6) merged.textOpacity = DEFAULT_DISPLAY.textOpacity;
  return merged;
}

interface GraphSettings {
  searchQuery: string;
  typeFilter: "all" | "diary" | "experience" | "knowledge";
  orphansOnly: boolean;
  colorGroups: boolean;
  domain: string | null;
  edgeFilter: string[];
  forces: ForcesConfig;
  display: DisplayConfig;
}

function loadSettings(): Partial<GraphSettings> | null {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<GraphSettings>;
    return parsed && typeof parsed === "object" ? parsed : null;
  } catch {
    return null;
  }
}

const savedSettings = loadSettings();
const typeValues = ["all", "diary", "experience", "knowledge"] as const;

/* ---- UI state ---- */
const settingsOpen = ref(false);
const activeTab = ref<"filters" | "groups" | "display" | "forces">("filters");
const searchQuery = ref(typeof savedSettings?.searchQuery === "string" ? savedSettings.searchQuery : "");
const typeFilter = ref<(typeof typeValues)[number]>(
  typeValues.includes(savedSettings?.typeFilter as (typeof typeValues)[number])
    ? (savedSettings?.typeFilter as (typeof typeValues)[number])
    : "all",
);
const orphansOnly = ref(savedSettings?.orphansOnly === true);
const colorGroups = ref(savedSettings?.colorGroups !== false);
const domain = ref<string | null>(typeof savedSettings?.domain === "string" ? savedSettings.domain : null);
const edgeFilter = ref<string[]>(Array.isArray(savedSettings?.edgeFilter) ? savedSettings.edgeFilter.filter((item) => typeof item === "string") : []);

/* ---- Forces & Display ---- */
const forces = reactive<ForcesConfig>({ ...DEFAULT_FORCES, ...(savedSettings?.forces ?? {}) });
const display = reactive<DisplayConfig>(migrateDisplay(savedSettings?.display));

/* ---- Engine ---- */
const canvasHost = ref<HTMLElement | null>(null);
// 选中状态必须落在响应式 ref 里：引擎内部的 selectedId 是普通字段，
// 不接 onSelect 回调的话，点节点后任何依赖它的 computed 都不会重算（信息卡从不出现）
const selectedNodeId = ref<string | null>(null);
const { liveStats, mount, setData, setForces, setDisplay, select, restoreNodes, search, fitView, zoomBy, replayGrowth, hasNavigated } = useGraphEngine({
  onSelect: (id) => {
    selectedNodeId.value = id;
  },
});

/* ---- 数据 ---- */
const EMPTY_GRAPH: GraphData = { nodes: [], edges: [] };
const graphData = ref<GraphData>(EMPTY_GRAPH);
const graphLoading = ref(false);
const graphError = ref("");
/** 全量图（不受领域过滤影响），供领域下拉取选项 */
const fullGraph = ref<GraphData>(EMPTY_GRAPH);

async function loadGraph() {
  graphLoading.value = true;
  graphError.value = "";
  try {
    let data: GraphData;
    if (isLocal.value && localId.value) {
      data = await fetchLocalGraph(localId.value, localType.value, localDepth.value);
      // 全量图保持不动，领域下拉继续用它
    } else if (!domain.value) {
      data = await fetchGraph(null);
      // 无领域过滤时返回的就是全图，顺手更新领域下拉的数据源
      fullGraph.value = data;
    } else {
      // 领域过滤：先保证全量图（领域下拉的数据源）存在，再取过滤图
      const [full, filtered] = await Promise.all([
        fullGraph.value.nodes.length ? Promise.resolve(fullGraph.value) : fetchGraph(null),
        fetchGraph(domain.value),
      ]);
      fullGraph.value = full;
      if (!filtered.nodes.length && full.nodes.length) {
        // 保存的领域过滤已失效（旧数据/mock 时代的领域名，现在聚合不出节点）：
        // 自动回退全图并清除失效设置，否则领域下拉为空、过滤永远无法解除
        domain.value = null;
        return;
      }
      data = filtered;
    }
    // 关键：把取到的图写回响应式状态，watch(graphData) 才会触发渲染
    graphData.value = data;
  } catch (error) {
    graphData.value = { nodes: [], edges: [] };
    graphError.value = error instanceof Error ? error.message : String(error);
  } finally {
    graphLoading.value = false;
  }
}

const graphStatsAll = computed(() => graphStats(graphData.value));

const edgeRelationTypes = computed(() => {
  const counts: Record<string, number> = {};
  graphData.value.edges.forEach((e) => { counts[e.label] = (counts[e.label] ?? 0) + 1; });
  const labelMap: Record<string, string> = {
    提炼: "提炼（日记→经验）", 沉淀: "沉淀（经验→知识）",
    关联: "关联（日记→知识）", 相关: "相关（知识↔知识）", 归属: "归属（实体→领域）",
    关联日记: "关联日记（日记↔日记）",
  };
  return Object.entries(counts).map(([value, count]) => ({ value, label: labelMap[value] ?? value, count })).sort((a, b) => b.count - a.count);
});

const domainOptions = computed(() =>
  fullGraph.value.nodes
    .filter((n) => n.type === "domain")
    .map((n) => ({ name: n.label, count: Math.round((n.weight - 8) / 1.6) })),
);

const searchHits = computed(() => {
  const q = searchQuery.value.trim().toLowerCase();
  if (!q) return 0;
  return graphData.value.nodes.filter((n) => n.label.toLowerCase().includes(q)).length;
});

/* ---- 辅助 ---- */
const tabs = [
  { key: "filters" as const, label: "Filters" },
  { key: "groups" as const, label: "Groups" },
  { key: "display" as const, label: "Display" },
  { key: "forces" as const, label: "Forces" },
];

function toInput(n: any, deg: number, colorGroupsOn: boolean): GraphNodeInput {
  const colorMap: Record<string, string> = { diary: "#4d9fff", experience: "#b07fff", knowledge: "#4fd1a5", domain: "#cfcfcf" };
  return {
    id: n.id, label: n.label, type: n.type, domain: n.domain,
    degree: deg,
    // 领域是布局的结构中心，基础尺寸抬高一档让它在图里一眼可辨
    size: n.type === "domain" ? 11 + Math.sqrt(deg) * 5 : 5 + Math.sqrt(deg) * 5,
    color: colorGroupsOn ? (colorMap[n.type] ?? "#8a8a8d") : "#8a8a8d",
    refId: n.refId,
    updatedAt: n.updatedAt,
  };
}

/* ---- 选中节点：右侧预览抽屉（相关引用同款交互） ---- */
const typeLabel: Record<string, string> = { diary: "日记", experience: "经验", knowledge: "知识", domain: "领域" };

const selectedNode = computed(() => {
  const id = selectedNodeId.value;
  if (!id) return null;
  const node = graphData.value.nodes.find((item) => item.id === id);
  if (!node) return null;
  const degree = graphData.value.edges.reduce(
    (count, edge) => count + (edge.source === id || edge.target === id ? 1 : 0),
    0,
  );
  return { ...node, degree };
});

/** 摘要从 library 取（经验优先给结论）；domain 节点没有实体摘要 */
const nodeSummary = computed(() => {
  const node = selectedNode.value;
  if (!node || node.type === "domain") return "";
  if (node.type === "diary") return library.diaryById(node.refId)?.summary ?? "";
  if (node.type === "experience") {
    const experience = library.experienceById(node.refId);
    return experience?.lesson || experience?.problem || "";
  }
  return library.knowledgeById(node.refId)?.summary ?? "";
});

/** 正文预览：抽屉打开后按需拉全量资产，graph 接口本身不带内容 */
const nodeContent = ref("");
const nodeDetailLoading = ref(false);
const nodeContentError = ref(false);
const drawerEl = ref<HTMLElement | null>(null);

/** 请求序列号：快速连续切换节点时，晚到的旧响应不得覆盖新选中节点的数据 */
let detailSeq = 0;

watch(selectedNode, async (node) => {
  const seq = ++detailSeq;
  nodeContent.value = "";
  nodeContentError.value = false;
  if (!node || node.type === "domain" || !node.refId) {
    nodeDetailLoading.value = false;
    return;
  }
  nodeDetailLoading.value = true;
  try {
    let content = "";
    if (node.type === "diary") {
      content = (await library.fetchDiary(node.refId))?.content ?? "";
    } else if (node.type === "experience") {
      const experience = await library.fetchExperience(node.refId);
      content = [experience?.problem, experience?.solution, experience?.lesson]
        .filter(Boolean)
        .join("\n\n");
    } else if (node.type === "knowledge") {
      content = (await library.fetchKnowledgeItem(node.refId))?.content ?? "";
    }
    if (seq !== detailSeq) return;
    nodeContent.value = content;
  } catch {
    // 内容预览是增强信息：失败保留摘要与元数据，正文区轻量提示
    if (seq === detailSeq) nodeContentError.value = true;
  } finally {
    if (seq === detailSeq) nodeDetailLoading.value = false;
  }
});

interface NeighborItem {
  id: string;
  label: string;
  type: string;
  rel: string;
}

/** 当前节点的全部邻接（用全量图，不受画布过滤影响），点击可在图内跳转 */
const neighbors = computed<NeighborItem[]>(() => {
  const node = selectedNode.value;
  if (!node) return [];
  const nodeById = new Map(graphData.value.nodes.map((item) => [item.id, item]));
  const rows: NeighborItem[] = [];
  for (const edge of graphData.value.edges) {
    const neighborId = edge.source === node.id ? edge.target : edge.target === node.id ? edge.source : null;
    if (!neighborId) continue;
    const neighbor = nodeById.get(neighborId);
    if (neighbor) {
      rows.push({ id: neighbor.id, label: neighbor.label, type: neighbor.type, rel: edge.label });
    }
  }
  return rows;
});

function selectNeighbor(item: NeighborItem) {
  select(item.id);
  selectedNodeId.value = item.id;
}

function closeDrawer() {
  select(null);
  selectedNodeId.value = null;
}

/* ---- 抽屉键盘与焦点 ---- */
let lastFocused: HTMLElement | null = null;

function onWindowKeydown(e: KeyboardEvent) {
  if (e.key === "Escape" && selectedNodeId.value) closeDrawer();
}

watch(selectedNodeId, (id, prev) => {
  if (id && !prev) {
    // 打开：记录来源焦点并落入抽屉，键盘用户可直接 Tab 到关闭/关联节点
    lastFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    nextTick(() => drawerEl.value?.focus());
  } else if (!id && prev) {
    // 关闭：把焦点还给触发前的元素（画布节点非 DOM 元素，通常回到 body）
    lastFocused?.focus();
    lastFocused = null;
  }
});

function openNode(n: { type: string; refId?: string }) {
  if (!n.refId || n.type === "domain") return;
  if (n.type === "diary") router.push(`/diaries/${n.refId}`);
  else if (n.type === "experience") router.push(`/experiences/${n.refId}`);
  else if (n.type === "knowledge") router.push(`/knowledge/${n.refId}`);
}

function buildInput(): { nodes: GraphNodeInput[]; edges: GraphEdgeInput[] } {
  const g = graphData.value;
  const degMap = new Map<string, number>();
  g.edges.forEach((e) => {
    degMap.set(e.source, (degMap.get(e.source) ?? 0) + 1);
    degMap.set(e.target, (degMap.get(e.target) ?? 0) + 1);
  });

  let nodes = g.nodes;
  const needle = searchQuery.value.trim().toLowerCase();
  if (typeFilter.value !== "all") nodes = nodes.filter((n) => n.type === typeFilter.value);
  if (needle) nodes = nodes.filter((n) => n.label.toLowerCase().includes(needle));
  if (orphansOnly.value) nodes = nodes.filter((n) => (degMap.get(n.id) ?? 0) <= 1);

  const nodeIds = new Set(nodes.map((n) => n.id));
  let edges = g.edges.filter((e) => nodeIds.has(e.source) && nodeIds.has(e.target));
  if (edgeFilter.value.length > 0) edges = edges.filter((e) => edgeFilter.value.includes(e.label));

  return {
    nodes: nodes.map((n) => toInput(n, degMap.get(n.id) ?? 0, colorGroups.value)),
    edges: edges.map((e) => ({ id: e.id, source: e.source, target: e.target, rel: e.label })),
  };
}


function reloadLocal() {
  const d = buildInput();
  setData(d.nodes, d.edges);
  setTimeout(() => fitView(), 300);
}

/** 从详情页跳转而来（/graph/local/:id）：局部图就绪后自动选中中心节点并打开预览抽屉 */
function focusLocalNode() {
  if (!isLocal.value || !localId.value) return;
  const node = graphData.value.nodes.find(
    (item) => item.type === localType.value && item.refId === localId.value,
  );
  if (node) {
    select(node.id);
    selectedNodeId.value = node.id;
  }
}

function currentSettings(): GraphSettings {
  return {
    searchQuery: searchQuery.value,
    typeFilter: typeFilter.value,
    orphansOnly: orphansOnly.value,
    colorGroups: colorGroups.value,
    domain: domain.value,
    edgeFilter: [...edgeFilter.value],
    forces: { ...forces },
    display: { ...display },
  };
}

function resetSettings() {
  searchQuery.value = "";
  typeFilter.value = "all";
  orphansOnly.value = false;
  colorGroups.value = true;
  domain.value = null;
  edgeFilter.value = [];
  Object.assign(forces, DEFAULT_FORCES);
  Object.assign(display, DEFAULT_DISPLAY);
  // 显式用较强的 alpha 播放重排动画（forces 的 deep watch 也会触发一次 0.3 的轻动画，
  // nextTick 保证本次 0.6 在其后执行并覆盖）
  nextTick(() => setForces({ ...DEFAULT_FORCES }, 0.6));
}

/* ---- Watches ---- */
watch(forces, (f) => setForces({ ...f }), { deep: true });
watch(display, (d) => setDisplay({ ...d }), { deep: true });
watch(currentSettings, (value) => {
  localStorage.setItem(SETTINGS_KEY, JSON.stringify(value));
}, { deep: true });
watch(colorGroups, () => { const d = buildInput(); setData(d.nodes, d.edges); setTimeout(() => fitView(), 300); });
watch([typeFilter, orphansOnly, edgeFilter], () => { const d = buildInput(); setData(d.nodes, d.edges); setTimeout(() => fitView(), 300); });
watch(searchQuery, (q) => search(q));
watch(graphData, () => { const d = buildInput(); setData(d.nodes, d.edges); setTimeout(() => { if (!hasNavigated()) fitView(50); }, 300); focusLocalNode(); });
watch([isLocal, localId, localDepth, domain], () => { void loadGraph(); });

/* ---- Mount ---- */
onMounted(async () => {
  window.addEventListener("keydown", onWindowKeydown);
  if (!canvasHost.value) return;
  // 数据加载与引擎挂载并行发起，但 setData 前保证两者都完成，
  // 避免数据先到、watch 里的 setData 在引擎未就绪时被静默丢弃
  const firstLoad = loadGraph();
  await mount(canvasHost.value);
  await firstLoad;
  // alpha 必须传 0：布局已在引擎内预跑到平衡态并冻结，这里只是把用户保存的
  // 力度参数应用上去。默认 alpha 0.3 会重新唤醒模拟，节点在打开后一秒内漂移，
  // 后续 300/500/1000ms 的 fitView 按漂移中的包围盒重算缩放目标，目标一变
  // 相机就跳——正是「刚打开缩放顿挫」的元凶。
  setForces({ ...forces }, 0);
  setDisplay({ ...display });
  search(searchQuery.value);
  const d = buildInput();
  setData(d.nodes, d.edges);
  focusLocalNode();
  // 初始几次 fitView 让图居中：带相机飞行动画（用户反馈动效是预期行为，勿传 instant）。
  // 补位 refit 必须给用户让位：只要用户已经手动缩放/拖动过相机，
  // 就不能把他拉回适配视角（否则打开头一秒内缩放会被定时器弹回原大小）。
  fitView(50);
  setTimeout(() => { if (!hasNavigated()) fitView(50); }, 500);
  setTimeout(() => { if (!hasNavigated()) fitView(50); }, 1000);
});

onBeforeUnmount(() => {
  window.removeEventListener("keydown", onWindowKeydown);
});
</script>

<style scoped>
.graph-page {
  position: fixed;
  top: var(--topbar-h, 41px);
  bottom: 0;
  left: var(--rail-w, 232px);
  right: 0;
  width: auto;
  z-index: 5;
}
.canvas-area { position: relative; width: 100%; height: 100%; }

/* 齿轮 */
/* 加载 / 错误提示 */
.graph-note { position: absolute; top: 12px; left: 12px; z-index: 30; display: flex; align-items: center; gap: 8px; padding: 6px 12px; border: 1px solid var(--line); border-radius: 5px; background: color-mix(in srgb, var(--paper) 90%, transparent); backdrop-filter: blur(8px); color: var(--mute); font-size: 12.5px; }
.graph-note.error { color: var(--danger); border-color: var(--danger); }

.gear-btn { position: absolute; top: 12px; right: 12px; z-index: 30; width: 32px; height: 32px; display: flex; align-items: center; justify-content: center; border: 1px solid var(--line); border-radius: 5px; background: color-mix(in srgb, var(--paper) 88%, transparent); backdrop-filter: blur(8px); color: var(--mute); font-size: 16px; cursor: pointer; transition: color 0.18s, border-color 0.18s; }
.gear-btn:hover, .gear-btn.on { color: var(--ink); border-color: var(--ink-2); }

/* 设置面板 */
.settings-panel { position: absolute; top: 52px; right: 12px; z-index: 40; width: 300px; max-height: calc(100% - 72px); background: color-mix(in srgb, var(--paper) 92%, transparent); border: 1px solid var(--line); border-radius: 6px; backdrop-filter: blur(14px); display: flex; flex-direction: column; overflow: hidden; }
.panel-enter-active, .panel-leave-active { transition: opacity 0.16s ease-out, transform 0.16s ease-out; }
.panel-enter-from, .panel-leave-to { opacity: 0; transform: translateY(-6px); }
.panel-tabs { display: flex; border-bottom: 1px solid var(--line); padding: 0 4px; }
.tab-btn { flex: 1; padding: 8px 0; border: 0; background: transparent; color: var(--mute); font-size: 11px; font-weight: 500; letter-spacing: 0.04em; cursor: pointer; border-bottom: 2px solid transparent; margin-bottom: -1px; transition: color 0.18s; }
.tab-btn:hover { color: var(--ink); }
.tab-btn.active { color: var(--ink); border-bottom-color: var(--ink); }
.panel-body { padding: 10px 14px 14px; overflow-y: auto; display: flex; flex-direction: column; gap: 14px; }
.panel-foot { padding: 10px 14px 12px; border-top: 1px solid var(--line); }

/* Panel section */
.ps { display: flex; flex-direction: column; gap: 5px; }
.ps-label { font-size: 10.5px; text-transform: uppercase; letter-spacing: 0.08em; color: var(--faint); font-weight: 500; }
.ps-hint { margin: 0; font-size: 11px; color: var(--mute); }
.ps-hint b { color: var(--ink); font-weight: 500; }
.ps-input { font-size: 12.5px; padding: 5px 8px; }
.ps-radios, .ps-checks, .ps-list { display: flex; flex-direction: column; gap: 1px; }
.ps-radio, .ps-check { display: flex; align-items: center; gap: 6px; padding: 4px 6px; border-radius: 4px; font-size: 12.5px; color: var(--mute); cursor: pointer; transition: background 0.15s, color 0.15s; }
.ps-radio:hover, .ps-check:hover { background: var(--hover); color: var(--ink); }
.ps-radio:has(input:checked), .ps-check:has(input:checked) { color: var(--ink); }
.ps-radio input, .ps-check input { margin: 0; accent-color: var(--ink); }
.ps-count { margin-left: auto; font-family: var(--mono); font-size: 11px; }
.dot { width: 6px; height: 6px; border-radius: 50%; flex-shrink: 0; }
.ps-item { display: flex; align-items: center; gap: 6px; padding: 4px 6px; border: 0; border-radius: 4px; background: transparent; color: var(--mute); font-size: 12.5px; text-align: left; cursor: pointer; transition: background 0.15s, color 0.15s; }
.ps-item:hover { background: var(--hover); color: var(--ink); }
.ps-item.on { background: var(--hover-strong); color: var(--ink); }
.grow { flex: 1; min-width: 0; }
.toggle-row { padding: 6px; border-radius: 4px; }

/* Range */
.range-row { display: flex; align-items: center; gap: 6px; }
.range-val { font-family: var(--mono); font-size: 11px; color: var(--ink); min-width: 32px; text-align: right; }
.ps-range { -webkit-appearance: none; appearance: none; width: 100%; height: 3px; background: var(--line); border-radius: 2px; outline: none; }
.ps-range::-webkit-slider-thumb { -webkit-appearance: none; width: 12px; height: 12px; border-radius: 50%; background: var(--ink); cursor: pointer; border: 0; }
.ps-range::-moz-range-thumb { width: 12px; height: 12px; border-radius: 50%; background: var(--ink); cursor: pointer; border: 0; }

/* 图例 */
.legend { display: flex; flex-direction: column; gap: 4px; }
.legend-row { display: flex; align-items: center; gap: 8px; font-size: 11px; color: var(--mute); }
.ldot { width: 8px; height: 8px; border-radius: 50%; flex-shrink: 0; background: var(--mute); }

/* 缩放 */
.zoom-float { position: absolute; bottom: 44px; right: 12px; z-index: 20; display: flex; flex-direction: column; gap: 2px; }
.zbtn { width: 28px; height: 28px; display: flex; align-items: center; justify-content: center; border: 1px solid var(--line); border-radius: 4px; background: color-mix(in srgb, var(--paper) 88%, transparent); backdrop-filter: blur(8px); color: var(--mute); font-size: 14px; cursor: pointer; transition: color 0.15s, border-color 0.15s; }
.zbtn:hover { color: var(--ink); border-color: var(--ink-2); }

/* 状态栏 */
.status-pill { position: absolute; bottom: 10px; left: 50%; transform: translateX(-50%); z-index: 20; display: flex; align-items: center; gap: 6px; padding: 4px 14px; background: color-mix(in srgb, var(--paper) 85%, transparent); border: 1px solid var(--line); border-radius: 20px; backdrop-filter: blur(10px); font-size: 11px; font-family: var(--mono); color: var(--mute); white-space: nowrap; }
.status-pill b { color: var(--ink); font-weight: 500; }
.local-tag { background: rgba(131,179,164,0.2); color: #a8d6c1; padding: 1px 6px; border-radius: 3px; font-size: 10px; font-weight: 500; }
.depth-label { display: flex; align-items: center; gap: 4px; font-size: 11px; color: var(--mute); }
.depth-select { background: transparent; border: 1px solid var(--line); border-radius: 3px; color: var(--ink); font-size: 11px; padding: 1px 4px; font-family: var(--mono); }

.full-w { width: 100%; }

/* ============ 选中节点预览抽屉（相关引用同款） ============ */
/* 类型徽标配色统一收敛为组件级变量；浅色主题在下方单独覆盖保证对比度 */
.node-drawer {
  --badge-diary-bg: rgba(125, 155, 191, 0.2);
  --badge-diary-ink: #a9c1d9;
  --badge-experience-bg: rgba(168, 155, 191, 0.2);
  --badge-experience-ink: #c5b8d5;
  --badge-knowledge-bg: rgba(131, 179, 164, 0.2);
  --badge-knowledge-ink: #a9d7c2;
  --badge-domain-bg: rgba(207, 207, 207, 0.16);
  --badge-domain-ink: var(--ink-2);

  position: absolute;
  top: 12px;
  right: 12px;
  width: clamp(340px, 27vw, 420px);
  max-height: calc(100% - 24px);
  display: flex;
  flex-direction: column;
  background: var(--paper);
  border: 1px solid var(--line-2);
  border-radius: 12px;
  box-shadow: -12px 0 32px rgba(0, 0, 0, 0.18);
  z-index: 35;
  animation: drawer-slide 0.18s ease-out;
  outline: none;
}

html[data-theme="light"] .node-drawer {
  --badge-diary-bg: rgba(74, 106, 140, 0.14);
  --badge-diary-ink: #48678a;
  --badge-experience-bg: rgba(122, 104, 158, 0.14);
  --badge-experience-ink: #675789;
  --badge-knowledge-bg: rgba(80, 140, 118, 0.14);
  --badge-knowledge-ink: #3d715c;
  --badge-domain-bg: rgba(26, 26, 28, 0.07);
  --badge-domain-ink: var(--ink-2);
  box-shadow: -12px 0 32px rgba(0, 0, 0, 0.1);
}

@keyframes drawer-slide {
  from {
    transform: translateX(12px);
    opacity: 0;
  }
  to {
    transform: none;
    opacity: 1;
  }
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 52px;
  padding: 10px 12px 10px 14px;
  border-bottom: 1px solid var(--line-2);
  font-size: 13px;
}

.ref-head-group {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.ref-close {
  flex: 0 0 auto;
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--mute);
  font-size: 13px;
  line-height: 1;
  cursor: pointer;
  transition: color 0.12s, background 0.12s;
}

.ref-close:hover {
  color: var(--ink);
  background: var(--hover);
}

.ref-close:focus-visible {
  outline: 1px solid var(--line-1);
}

/* 类型徽标（低饱和独立配色，走上方组件变量） */
.card-kind {
  font-size: 10px;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  padding: 2px 7px;
  border-radius: 4px;
  font-weight: 500;
  flex: 0 0 auto;
}

.kind-diary { background: var(--badge-diary-bg); color: var(--badge-diary-ink); }
.kind-experience { background: var(--badge-experience-bg); color: var(--badge-experience-ink); }
.kind-knowledge { background: var(--badge-knowledge-bg); color: var(--badge-knowledge-ink); }
.kind-domain { background: var(--badge-domain-bg); color: var(--badge-domain-ink); }

/* 领域名：次级信息，不与标题争层级 */
.card-domain {
  font-size: 11px;
  font-family: var(--mono);
  color: var(--ink-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.drawer-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 14px 16px;
}

/* 切换节点时主体内容轻量淡出淡入（120ms），抽屉本身不重滑 */
.drawer-inner {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.swap-enter-active,
.swap-leave-active {
  transition: opacity 0.12s ease-out;
}

.swap-enter-from,
.swap-leave-to {
  opacity: 0;
}

.drawer-title {
  font-size: 16px;
  font-weight: 650;
  color: var(--ink);
  line-height: 1.5;
  word-break: break-word;
}

.drawer-summary {
  margin: 0;
  font-size: 13px;
  color: var(--ink-2);
  line-height: 1.75;
}

/* 正文区：eyebrow 轻标识 + 内嵌纸面块 */
.drawer-content-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.drawer-eyebrow {
  font-size: 10.5px;
  color: var(--faint);
  letter-spacing: 0.14em;
}

.drawer-content {
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: var(--surface-2);
  color: var(--ink);
  font-size: 12.5px;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 280px;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scrollbar-color: var(--line-1) transparent;
}

.drawer-content::-webkit-scrollbar {
  width: 6px;
}

.drawer-content::-webkit-scrollbar-thumb {
  background: var(--line-1);
  border-radius: 3px;
}

.drawer-content::-webkit-scrollbar-track {
  background: transparent;
}

/* 骨架屏：首次打开占位，避免内容到达时布局跳动 */
.drawer-skeleton {
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: var(--surface-2);
}

.sk-line {
  position: relative;
  height: 12px;
  border-radius: 4px;
  background: var(--skel);
  overflow: hidden;
}

.sk-line::after {
  content: "";
  position: absolute;
  inset: 0;
  transform: translateX(-100%);
  background: linear-gradient(90deg, transparent, var(--hover-strong), transparent);
  animation: sk-shimmer 1.2s infinite;
}

.sk-line.w90 { width: 90%; }
.sk-line.w75 { width: 75%; }
.sk-line.w60 { width: 60%; }

@keyframes sk-shimmer {
  to { transform: translateX(100%); }
}

/* 空态 / 失败提示：虚线框轻提示，看起来不像输入框 */
.drawer-fallback {
  margin: 0;
  padding: 12px;
  border: 1px dashed var(--line-2);
  border-radius: 9px;
  color: var(--mute);
  font-size: 12.5px;
  line-height: 1.6;
}

.drawer-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  font-size: 11px;
  color: var(--mute);
}

.drawer-meta b {
  font-family: var(--mono);
  color: var(--ink);
  font-weight: 500;
}

.drawer-links {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 2px;
}

.drawer-links-title {
  font-size: 11px;
  color: var(--mute);
  letter-spacing: 0.04em;
}

/* 图内跳转行：关系徽标 + 邻居标题 + 方向提示，整行可点、键盘可达 */
.link-card {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.12s, background 0.12s;
}

.link-card:hover {
  border-color: var(--line-1);
  background: var(--hover);
}

.link-card:focus-visible {
  outline: 1px solid var(--line-1);
  outline-offset: 1px;
}

.link-rel {
  flex: 0 0 auto;
  font-size: 10px;
  color: var(--mute);
  font-family: var(--mono);
  padding: 1px 6px;
  border: 1px solid var(--line-2);
  border-radius: 4px;
}

.link-label {
  flex: 1;
  min-width: 0;
  font-size: 12.5px;
  color: var(--ink-2);
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.link-card:hover .link-label {
  color: var(--ink);
}

.link-arrow {
  flex: 0 0 auto;
  color: var(--faint);
  font-size: 12px;
  transition: color 0.12s, transform 0.12s;
}

.link-card:hover .link-arrow {
  color: var(--ink-2);
  transform: translateX(2px);
}

.drawer-foot {
  padding: 12px 14px;
  border-top: 1px solid var(--line-2);
}

.drawer-cta {
  height: 36px;
}

/* 抽屉开合：开 180ms / 关 150ms */
.card-enter-active { transition: opacity 0.18s ease-out, transform 0.18s ease-out; }
.card-leave-active { transition: opacity 0.15s ease-in, transform 0.15s ease-in; }
.card-enter-from, .card-leave-to { opacity: 0; transform: translateX(12px); }

/* 设置面板打开时抽屉左移让位（面板宽 300 + 右边距 12 + 间隙 12），避免重叠 */
.node-drawer { transition: right 0.2s ease-out; }
.node-drawer.settings-shift { right: 324px; }

@media (max-width: 640px) {
  .node-drawer {
    width: min(92vw, 420px);
  }
  /* 窄屏放不下「抽屉 + 设置面板」并排，抽屉回到底部全宽（保持原有布局） */
  .node-drawer.settings-shift { right: 12px; }
}

@media (prefers-reduced-motion: reduce) {
  .node-drawer { animation: none; transition: none; }
  .card-enter-active, .card-leave-active,
  .swap-enter-active, .swap-leave-active,
  .link-card, .link-card:hover .link-arrow, .link-arrow { transition: none; }
  .sk-line::after { animation: none; }
}
</style>
