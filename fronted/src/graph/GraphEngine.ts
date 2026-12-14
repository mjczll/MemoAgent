/**
 * GraphEngine — Obsidian 风格关系图谱核心引擎
 *
 * PixiJS 8 渲染 + d3-force 3 物理模拟
 * 职责：渲染、物理、Camera、交互
 */
import { Application, Container, Graphics, Text, type ApplicationOptions } from "pixi.js";
import {
  forceSimulation,
  forceManyBody,
  forceLink,
  forceCenter,
  forceCollide,
  forceX,
  forceY,
  type SimulationNodeDatum,
  type SimulationLinkDatum,
  type Simulation,
} from "d3-force";

/* ================================================================
 * 类型
 * ================================================================ */

export interface GraphNodeInput {
  id: string;
  label: string;
  type: string;
  domain: string;
  degree: number;
  size: number;
  color: string;
  refId?: string;
  updatedAt?: string;
  summary?: string;
}

export interface GraphEdgeInput {
  id: string;
  source: string;
  target: string;
  rel: string;
}

export interface ForcesConfig {
  center: number;
  repulsion: number;
  attraction: number;
  linkLength: number;
}

export interface DisplayConfig {
  showLabels: boolean;
  textOpacity: number;
  nodeScale: number;
  linkWidth: number;
}

interface SimNode extends SimulationNodeDatum {
  id: string;
  label: string;
  type: string;
  domain: string;
  degree: number;
  size: number;
  color: string;
  refId?: string;
  summary?: string;
  updatedAt?: string;
  _originX?: number;
  _originY?: number;
  /** initSim 排布完成时的初始位置（还原节点用） */
  _homeX?: number;
  _homeY?: number;
}

interface SimEdge extends SimulationLinkDatum<SimNode> {
  id: string;
  rel: string;
}

export interface GraphEngineEvents {
  onHover: (id: string | null) => void;
  onSelect: (id: string | null) => void;
  onStats: (s: { nodes: number; edges: number }) => void;
}

/* ================================================================
 * GraphEngine
 * ================================================================ */

export class GraphEngine {
  private app: Application;
  private world!: Container;
  private edgeCanvas!: HTMLCanvasElement;
  private edgeCtx!: CanvasRenderingContext2D;
  private nodeC!: Container;
  private glowG!: Graphics;
  private labelC!: Container;

  private simNodes: SimNode[] = [];
  private simEdges: SimEdge[] = [];
  private sim!: Simulation<SimNode, SimEdge>;

  private adj = new Map<string, Set<string>>();
  private nodeMap = new Map<string, SimNode>();
  private pixiNodes = new Map<string, Graphics>();
  private pixiLabels = new Map<string, Text>();

  private hoveredId: string | null = null;
  private selectedId: string | null = null;
  private searchNeedle = "";

  private cam = { x: 0, y: 0, zoom: 1 };
  private camTarget = { x: 0, y: 0, zoom: 1 };
  /** 上一次容器尺寸：resize 时用来把相机中心平移半个增量，保持内容居中 */
  private lastW = 0;
  private lastH = 0;
  private camAnimating = false;
  /** 用户是否手动操作过相机（滚轮/按钮缩放、拖画布、捏合）。打开后的一次性补位 fitView 用它让位 */
  private userNavigated = false;

  private forces: ForcesConfig = { center: 20, repulsion: 2000, attraction: 80, linkLength: 130 };
  private display: DisplayConfig = { showLabels: true, textOpacity: 0.9, nodeScale: 1, linkWidth: 1 };

  private grabbing = false;
  private grabNode: SimNode | null = null;
  private panning = false;
  private panLast = { x: 0, y: 0 };
  private dragOffset = { x: 0, y: 0 };
  private lastPinchDist = 0;
  private lastMouse = { x: 0, y: 0 };

  private growthTimer = 0;
  private events: GraphEngineEvents;
  private destroyed = false;
  private mounted = false;

  constructor(events: GraphEngineEvents) {
    this.events = events;
    this.app = new Application();
  }

  /* ---- 生命周期 ---- */

  async mount(container: HTMLElement): Promise<void> {
    if (this.mounted) return;

    const w = container.clientWidth || 800;
    const h = container.clientHeight || 600;

    try {
      await this.app.init({
        width: w,
        height: h,
        resizeTo: container,
        backgroundAlpha: 0,
        antialias: true,
        resolution: window.devicePixelRatio || 1,
        autoDensity: true,
      } as Partial<ApplicationOptions>);
    } catch (err) {
      console.error("[GraphEngine] init failed:", err);
      return;
    }

    container.appendChild(this.app.canvas as HTMLCanvasElement);

    // 创建 Canvas 2D 用于画连线（比 PixiJS Graphics 更可靠）
    this.edgeCanvas = document.createElement("canvas");
    this.edgeCanvas.style.cssText = "position:absolute;top:0;left:0;width:100%;height:100%;pointer-events:none;z-index:1;";
    this.edgeCtx = this.edgeCanvas.getContext("2d")!;
    this.edgeCanvas.width = w * (window.devicePixelRatio || 1);
    this.edgeCanvas.height = h * (window.devicePixelRatio || 1);
    container.insertBefore(this.edgeCanvas, this.app.canvas as HTMLCanvasElement);
    // 确保 PixiJS canvas 在最上层，节点盖住连线
    (this.app.canvas as HTMLCanvasElement).style.position = "relative";
    (this.app.canvas as HTMLCanvasElement).style.zIndex = "2";
    // 关掉浏览器自带的触摸手势（页面捏合缩放、双击放大）——它们发生在画布
    // 合成层之外，与画布内自己的捏合缩放叠加会造成频闪/错位
    (this.app.canvas as HTMLCanvasElement).style.touchAction = "none";

    this.world = new Container();
    this.nodeC = new Container();
    this.glowG = new Graphics();
    this.labelC = new Container();

    this.world.addChild(this.glowG);
    this.world.addChild(this.nodeC);
    this.world.addChild(this.labelC);
    this.app.stage.addChild(this.world);

    this.cam.x = w / 2;
    this.cam.y = h / 2;
    this.camTarget.x = w / 2;
    this.camTarget.y = h / 2;
    this.lastW = w;
    this.lastH = h;
    this.world.position.set(this.cam.x, this.cam.y);
    this.world.scale.set(this.cam.zoom);

    this.bindEvents(container);
    this.mounted = true;
    this.app.ticker.add(this.tick);
  }

  /* ---- 数据 ---- */

  private clear(): void {
    this.sim?.stop();
    this.pixiNodes.forEach((g) => { this.nodeC.removeChild(g); g.destroy(); });
    this.pixiLabels.forEach((t) => { this.labelC.removeChild(t); t.destroy(); });
    this.pixiNodes.clear();
    this.pixiLabels.clear();
    this.nodeMap.clear();
    this.glowG.clear();
    if (this.edgeCtx) {
      const dpr = window.devicePixelRatio || 1;
      this.edgeCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
      this.edgeCtx.clearRect(0, 0, this.edgeCanvas.width / dpr, this.edgeCanvas.height / dpr);
    }
    this.simNodes = [];
    this.simEdges = [];
    this.hoveredId = null;
    this.selectedId = null;
  }

  setData(nodes: GraphNodeInput[], edges: GraphEdgeInput[]): void {
    this.clear();
    // 新数据意味着新的适配视角是预期行为，补位 refit 恢复生效
    this.userNavigated = false;
    this.buildAdj(nodes, edges);
    this.simNodes = nodes.map((n) => ({
      id: n.id, label: n.label, type: n.type, domain: n.domain,
      degree: n.degree, size: n.size, color: n.color,
      refId: n.refId, summary: n.summary, updatedAt: n.updatedAt,
      x: 0, y: 0, vx: 0, vy: 0,
    }));
    this.simEdges = edges.map((e) => ({ ...e, source: e.source, target: e.target })) as SimEdge[];
    this.nodeMap.clear();
    this.simNodes.forEach((n) => this.nodeMap.set(n.id, n));
    this.simNodes.forEach((n) => {
      n._originX = n.x;
      n._originY = n.y;
    });
    this.initSim();
    this.createPixiNodes();
    this.events.onStats({ nodes: this.simNodes.length, edges: this.simEdges.length });
  }

  private buildAdj(nodes: GraphNodeInput[], edges: GraphEdgeInput[]): void {
    this.adj.clear();
    nodes.forEach((n) => this.adj.set(n.id, new Set()));
    edges.forEach((e) => {
      this.adj.get(e.source)?.add(e.target);
      this.adj.get(e.target)?.add(e.source);
    });
  }

  /* ---- d3-force ---- */

  private initSim(): void {
    // 「领域中心辐射」布局：领域钉在中心圈、经验/知识围绕各自领域成簇、日记推到最外圈。
    // 领域节点在物理模拟中固定（fx/fy），簇结构不会被斥力冲散。
    const domains = this.simNodes.filter((nd) => nd.type === "domain");
    const midNodes = this.simNodes.filter((nd) => nd.type === "experience" || nd.type === "knowledge");
    const diaryNodes = this.simNodes.filter((nd) => nd.type === "diary" || (nd.type !== "domain" && nd.degree === 0));
    const domainSet = new Set(domains);
    const midSet = new Set(midNodes);
    const diarySet = new Set(diaryNodes);
    const rest = this.simNodes.filter((nd) => !domainSet.has(nd) && !midSet.has(nd) && !diarySet.has(nd));

    // 领域环半径按领域数给足弧长（每簇约 320px），领域再多也互不挤压；
    // 旧版把所有领域挤在 ~66px 的小圈上，簇与簇直接糊成一团
    const domainR = domains.length <= 1 ? 0 : Math.min(640, Math.max(200, (domains.length * 320) / (2 * Math.PI)));
    const outerR = domainR + 430;

    const placeRing = (list: SimNode[], radius: number): void => {
      list.forEach((node, i) => {
        const angle = (2 * Math.PI * i) / (list.length || 1);
        node.x = Math.cos(angle) * radius;
        node.y = Math.sin(angle) * radius;
      });
    };

    // 领域落位并钉住；同时记下每个领域的方向角，供日记对齐
    const angleByDomain = new Map<string, number>();
    domains.forEach((node, i) => {
      const angle = domains.length === 1 ? 0 : (2 * Math.PI * i) / domains.length;
      node.x = Math.cos(angle) * domainR;
      node.y = Math.sin(angle) * domainR;
      node.fx = node.x;
      node.fy = node.y;
      angleByDomain.set(node.domain || node.label, angle);
    });

    // 经验/知识围绕自己的领域中心摆成小簇（簇半径随成员数扩大）
    const childrenByDomain = new Map<string, SimNode[]>();
    midNodes.forEach((node) => {
      const key = node.domain || "未分类";
      const list = childrenByDomain.get(key);
      if (list) list.push(node);
      else childrenByDomain.set(key, [node]);
    });
    const orphanChildren: SimNode[] = [];
    childrenByDomain.forEach((children, key) => {
      const anchor = domains.find((d) => (d.domain || d.label) === key);
      if (!anchor || anchor.x == null || anchor.y == null) {
        orphanChildren.push(...children);
        return;
      }
      const clusterR = Math.min(170, 46 + children.length * 24);
      children.forEach((node, i) => {
        const angle = (2 * Math.PI * i) / children.length;
        node.x = (anchor.x ?? 0) + Math.cos(angle) * clusterR;
        node.y = (anchor.y ?? 0) + Math.sin(angle) * clusterR;
      });
    });

    // 日记放最外圈：有提炼边的日记对齐所属领域方向，其余均匀铺满外圈
    const diaryAngles = new Map<string, number[]>();
    this.simEdges.forEach((edge) => {
      if (edge.rel !== "提炼") return;
      const s = typeof edge.source === "string" ? this.nodeMap.get(edge.source) : (edge.source as SimNode);
      const t = typeof edge.target === "string" ? this.nodeMap.get(edge.target) : (edge.target as SimNode);
      if (!s || !t) return;
      const diary = s.type === "diary" ? s : t.type === "diary" ? t : null;
      const exp = s.type === "experience" ? s : t.type === "experience" ? t : null;
      const angle = exp ? angleByDomain.get(exp.domain) : undefined;
      if (diary && angle != null) {
        const list = diaryAngles.get(diary.id);
        if (list) list.push(angle);
        else diaryAngles.set(diary.id, [angle]);
      }
    });
    const alignedByAngle = new Map<number, SimNode[]>();
    const freeDiaries: SimNode[] = [];
    diaryNodes.forEach((node) => {
      const angles = diaryAngles.get(node.id);
      if (angles?.length) {
        const avg = angles.reduce((sum, a) => sum + a, 0) / angles.length;
        const list = alignedByAngle.get(avg);
        if (list) list.push(node);
        else alignedByAngle.set(avg, [node]);
      } else {
        freeDiaries.push(node);
      }
    });
    alignedByAngle.forEach((group, base) => {
      group.forEach((node, i) => {
        const angle = base + (i - (group.length - 1) / 2) * 0.18;
        node.x = Math.cos(angle) * outerR;
        node.y = Math.sin(angle) * outerR;
      });
    });
    placeRing(freeDiaries, outerR);
    placeRing([...orphanChildren, ...rest], domainR + 200);

    // 共线退化保护：单领域/少量节点时，初始位会精确落在同一坐标轴上
    // （领域 0°、子节点 0°/180°、日记对齐领域角）。共线时斥力与引力的
    // y 分量恒为 0，预跑再多轮也只会保持一条直线。给每个未钉死节点加
    // 按 id 哈希的确定性微小偏移打破对称，力导向即可自然展开成松散布局；
    // 哈希保证同一数据每次进入图谱的布局一致，不引入随机漂移。
    const jitter = (seed: string): number => {
      let h = 2166136261;
      for (let i = 0; i < seed.length; i++) {
        h ^= seed.charCodeAt(i);
        h = Math.imul(h, 16777619);
      }
      return ((h >>> 0) % 2000) / 2000 - 0.5; // -0.5 ~ 0.5
    };
    this.simNodes.forEach((nd) => {
      if (nd.fx != null) return; // 钉死的领域节点不偏移
      nd.x = (nd.x ?? 0) + jitter(nd.id) * 24;
      nd.y = (nd.y ?? 0) + jitter(`${nd.id}#y`) * 24 + 0.001;
    });

    // 用极弱的力做微调，不让节点飞远。参数读 this.forces（面板可调），
    // 不再硬编码——否则 setData 后用户的力度设置会被静默重置。
    const f = this.forces;
    this.sim = forceSimulation<SimNode, SimEdge>(this.simNodes)
      .force("link", forceLink<SimNode, SimEdge>(this.simEdges)
        .id((d) => d.id)
        .distance((d) => this.linkDistance(d as SimEdge))
        .strength((d) => this.linkStrength(d as SimEdge)))
      .force("charge", forceManyBody<SimNode>()
        .strength(this.chargeStrength(f.repulsion))
        .distanceMax(this.chargeDistance(f.repulsion)))
      .force("center", forceCenter<SimNode>(0, 0).strength(f.center / 200))
      .force("collide", forceCollide<SimNode>()
        .radius((d) => d.size * 0.5 + 5))
      .alphaDecay(0.05)
      .velocityDecay(0.8)
      .on("tick", () => {});
    // 首帧前把模拟同步预跑到平衡态：页面进入即为最终布局，
    // 去掉「节点从初始环形位逐渐滑向平衡点」的收敛动画。
    for (let i = 0; i < 150; i++) {
      this.sim.tick();
    }
    this.sim.alpha(0);
    this.sim.stop();
    // 定格平衡布局位置：还原节点时以此为基准（_originX 会在拖拽开始时被复用，不可靠）
    this.simNodes.forEach((n) => {
      n._homeX = n.x ?? 0;
      n._homeY = n.y ?? 0;
    });
  }

  /**
   * 分层连线长度——「领域中心辐射」布局的核心：
   * 归属边最短，经验/知识紧贴领域中心；提炼边最长，日记被推到最外圈；
   * 沉淀/相关/关联日记居中。基准长度来自力度面板的「连线长度」，面板调参整体缩放。
   */
  private linkDistance(edge: SimEdge): number {
    const base = this.forces.linkLength;
    switch (edge.rel) {
      case "归属": return base * 0.55;
      case "提炼": return base * 1.6;
      case "关联日记": return base * 1.2;
      case "沉淀":
      case "相关": return base * 0.8;
      default: return base;
    }
  }

  /**
   * 分层连线拉力：归属边收得更紧让领域簇成团；
   * 提炼边拉力减半，日记不会被拽进中心区，稳定停在外圈。
   */
  private linkStrength(edge: SimEdge): number {
    const base = this.forces.attraction / 200;
    switch (edge.rel) {
      case "归属": return Math.min(0.9, base * 1.5);
      case "提炼": return base * 0.5;
      default: return base;
    }
  }

  private restoreTimer?: number;

  /**
   * 从当前位置平滑飞回初始布局（还原节点 / 生长动画共用）：
   * forceX/forceY 回位力 + alpha 0.6，约 1.4s 落定后撤力冻结——
   * 不预跑平衡、不自动适配视图，落点即最终状态。
   */
  private flyHome(): void {
    if (!this.sim) return;
    if (this.restoreTimer !== undefined) {
      window.clearTimeout(this.restoreTimer);
    }
    this.select(null);
    this.simNodes.forEach((n) => {
      n.vx = 0;
      n.vy = 0;
      n.fx = null;
      n.fy = null;
    });
    this.sim
      .force("homeX", forceX<SimNode>((d) => (d as SimNode)._homeX ?? 0).strength(0.25))
      .force("homeY", forceY<SimNode>((d) => (d as SimNode)._homeY ?? 0).strength(0.25));
    this.sim.alpha(0.6);
    this.restoreTimer = window.setTimeout(() => {
      this.sim?.force("homeX", null);
      this.sim?.force("homeY", null);
      this.sim?.alphaTarget(0);
      this.sim?.alpha(0);
      this.sim?.stop();
      // 领域节点重新钉回初始位置，保持「领域居中」的辐射结构不被后续扰动冲散
      this.simNodes.forEach((nd) => {
        if (nd.type === "domain") {
          nd.fx = nd._homeX ?? null;
          nd.fy = nd._homeY ?? null;
        }
      });
      this.restoreTimer = undefined;
    }, 1400);
  }

  /** 还原节点：从当前位置平滑飞回初始布局并冻结。 */
  restoreNodes(): void {
    this.flyHome();
  }

  /* ---- PixiJS 节点 ---- */

  private createPixiNodes(): void {
    this.simNodes.forEach((n) => {
      const g = new Graphics();
      g.circle(0, 0, 1).fill({ color: 0xffffff, alpha: 0 });
      g.eventMode = "static";
      g.cursor = "pointer";
      g.on("pointerover", () => this.onNodeHover(n.id));
      g.on("pointerout", () => this.onNodeHover(null));
      g.on("pointerdown", (e: any) => this.onNodeDown(n, e));
      this.nodeC.addChild(g);
      this.pixiNodes.set(n.id, g);

      const t = new Text({
        text: n.label,
        style: {
          fontSize: 11,
          fill: "#d2d2d6",
          fontFamily: "-apple-system, BlinkMacSystemFont, 'Segoe UI', Helvetica, Arial, sans-serif",
          fontWeight: "500",
          // 深色晕圈：星点/连线条过的背景上也能保住文字对比度
          dropShadow: { color: "#000000", blur: 4, distance: 0, alpha: 0.75 },
        },
      });
      t.anchor.set(0.5, 0);
      t.alpha = this.display.textOpacity;
      this.labelC.addChild(t);
      this.pixiLabels.set(n.id, t);
    });
  }

  /* ---- 渲染 ---- */

  private tick = (): void => {
    if (this.destroyed) return;
    this.lerpCam();
    this.stepSim();
    this.drawEdges();
    this.drawNodes();
    this.drawLabels();
    this.drawGlow();
    this.updateWorld();
  };

  /**
   * 推进 d3 力模拟。之前模拟从未被驱动（ticker 只绘制、on("tick") 为空回调），
   * 节点永远停在初始环形位置，力度面板的调节完全没有视觉效果。
   * alpha 低于稳定阈值后跳过推进，避免每帧白算。
   */
  private stepSim(): void {
    if (!this.sim) return;
    const alpha = this.sim.alpha();
    const target = this.sim.alphaTarget();
    if (alpha < this.sim.alphaMin() && target <= this.sim.alphaMin()) return;
    this.sim.tick();
  }

  private updateWorld(): void {
    this.world.position.set(this.cam.x, this.cam.y);
    this.world.scale.set(this.cam.zoom);
  }

  private drawEdges(): void {
    const ctx = this.edgeCtx;
    const canvas = this.edgeCanvas;
    const dpr = window.devicePixelRatio || 1;
    const w = canvas.width / dpr;
    const h = canvas.height / dpr;

    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);

    // 应用 camera 变换
    ctx.save();
    ctx.translate(this.cam.x, this.cam.y);
    ctx.scale(this.cam.zoom, this.cam.zoom);

    const lw = this.display.linkWidth;
    const cid = this.hoveredId ?? this.selectedId;
    const nb = cid ? this.adj.get(cid) : undefined;
    const dragId = this.grabbing ? this.grabNode?.id : null;
    const focusId = dragId || cid;
    const hasFocus = !!(focusId || this.searchNeedle);

    ctx.lineCap = "round";

    // Obsidian 同款：连线粗细按屏幕恒定（不随缩放变细消失）。
    // 画布变换会把世界坐标的线宽一起缩放，缩小视图时 0.5px 的线只剩零点几个屏幕像素、
    // 看起来就像渐隐了——这里按 1/zoom 反向补偿，只补偿缩小方向，放大时的既有观感不变。
    const z = this.cam.zoom;
    const widthComp = z < 1 ? Math.min(1 / z, 4) : 1;

    for (const e of this.simEdges) {
      const sn = e.source as SimNode;
      const tn = e.target as SimNode;
      const sx = sn.x, sy = sn.y, tx = tn.x, ty = tn.y;
      if (sx == null || sy == null || tx == null || ty == null) continue;

      let alpha = 0.12;
      let lineW = 0.5 * lw;
      let r = 138, g_ = 138, b = 141; // #8a8a8d

      if (hasFocus) {
        if (sn.id === focusId || tn.id === focusId) {
          alpha = 0.85; lineW = 1.5 * lw; r = 255; g_ = 255; b = 255;
        } else if (focusId && (this.adj.get(focusId)?.has(sn.id) || this.adj.get(focusId)?.has(tn.id))) {
          alpha = 0.5;
        } else {
          alpha = 0.04;
        }
      }

      if (this.searchNeedle) {
        const sm = this.nodeMap.get(sn.id);
        const tm = this.nodeMap.get(tn.id);
        const sHit = sm?.label.toLowerCase().includes(this.searchNeedle) ?? false;
        const tHit = tm?.label.toLowerCase().includes(this.searchNeedle) ?? false;
        if (sHit && tHit) { alpha = 0.8; r = 255; g_ = 255; b = 255; }
        else if (sHit || tHit) { alpha = 0.35; }
        else { alpha = 0.03; }
      }

      // 连线停在节点边缘，不画到圆心
      const dx = tx - sx, dy = ty - sy;
      const dist = Math.sqrt(dx * dx + dy * dy) || 1;
      const nr = (sn.size + tn.size) * 0.25 * this.display.nodeScale;
      const rA = Math.min(nr, dist * 0.4);
      const rB = Math.min(nr, dist * 0.4);
      const ux = dx / dist, uy = dy / dist;

      ctx.beginPath();
      ctx.moveTo(sx + ux * rA, sy + uy * rA);
      ctx.lineTo(tx - ux * rB, ty - uy * rB);
      ctx.strokeStyle = `rgba(${r},${g_},${b},${alpha})`;
      ctx.lineWidth = lineW * widthComp;
      ctx.stroke();
    }

    ctx.restore();
  }

  private drawNodes(): void {
    const z = this.cam.zoom;

    for (const n of this.simNodes) {
      const g = this.pixiNodes.get(n.id);
      if (!g || n.x == null) continue;

      g.position.set(n.x ?? 0, n.y ?? 0);
      g.clear();

      let alpha = 0.88;
      let scale = 1;
      let borderColor = 0x000000;
      let borderAlpha = 0;
      let borderW = 0;

      // 拖拽中：拖拽节点高亮，其余 dim
      if (this.grabbing && this.grabNode) {
        if (n.id === this.grabNode.id) {
          scale = 1.2;
          alpha = 1;
          borderW = 2;
          borderColor = 0xffffff;
          borderAlpha = 0.8;
        } else {
          const nb = this.adj.get(this.grabNode.id);
          alpha = nb?.has(n.id) ? 0.9 : 0.15;
        }
      } else if (this.hoveredId === n.id) {
        scale = 1.08;
        alpha = 1;
        borderW = 1;
        borderColor = 0xffffff;
        borderAlpha = 0.45;
      } else if (this.selectedId === n.id) {
        scale = 1.12;
        alpha = 1;
        borderW = 2;
        borderColor = 0xffffff;
        borderAlpha = 0.7;
      } else if (this.hoveredId || this.selectedId) {
        const cid = this.hoveredId ?? this.selectedId!;
        const nb = this.adj.get(cid);
        if (nb?.has(n.id)) {
          alpha = 0.95;
        } else {
          alpha = 0.12;
        }
      }

      if (!this.grabbing && this.searchNeedle) {
        const hit = n.label.toLowerCase().includes(this.searchNeedle);
        if (hit) { alpha = 1; scale = Math.max(scale, 1.1); }
        else if (this.hoveredId || this.selectedId) { /* keep existing */ }
        else { alpha = 0.08; }
      }

      const r = n.size * 0.5 * this.display.nodeScale * scale;
      const col = typeof n.color === "string" && n.color.startsWith("#")
        ? parseInt(n.color.replace("#", ""), 16) : 0x8a8a8d;

      g.circle(0, 0, r).fill({ color: col, alpha });
      if (borderW > 0) {
        g.circle(0, 0, r).stroke({ width: borderW, color: borderColor, alpha: borderAlpha });
      }
    }
  }

  private drawGlow(): void {
    // 已移除夸张的彩色光晕，hover 仅依赖节点描边与连线高亮，保持界面克制。
    this.glowG.clear();
  }

  private drawLabels(): void {
    const z = this.cam.zoom;
    const show = this.display.showLabels;
    const baseOp = this.display.textOpacity;
    const invZ = 1 / z;

    // Obsidian 同款：缩小视图时标题渐隐。渐隐只由缩放级别决定，与 hover/拖拽/搜索
    // 状态彻底解耦——之前把「有交互」当成「全局不渐隐」，导致拖动画布时全体标题
    // 突然变亮、松手后又突然变暗。豁免只作用于单个被强调的标题（见 emphasized）。
    const zoomFade = z >= 1 ? 1 : z <= 0.7 ? 0 : (z - 0.7) / 0.3;

    for (const n of this.simNodes) {
      const t = this.pixiLabels.get(n.id);
      if (!t || n.x == null) continue;

      // 全部节点默认显示标题（用户选择 C）；悬停/拖拽/搜索时另有高亮规则
      let vis = show;
      let op = baseOp;
      let fw: "400" | "500" | "600" | "700" = "500";
      let fs = 11;
      let col = "#d2d2d6";
      // 焦点标题（悬停/选中/拖拽中的节点、搜索命中）不参与缩放渐隐
      let emphasized = false;

      // 拖拽中：拖拽节点标签高亮
      if (this.grabbing && this.grabNode) {
        if (n.id === this.grabNode.id) {
          vis = true; op = 1; fw = "700"; fs = 12; col = "#ededee"; emphasized = true;
        } else {
          const nb = this.adj.get(this.grabNode.id);
          if (nb?.has(n.id)) { vis = true; op = 0.85; fw = "500"; col = "#c0c0c3"; }
          else { op = 0.08; }
        }
      } else if (this.hoveredId === n.id || this.selectedId === n.id) {
        vis = true;
        op = 1;
        fw = "600";
        fs = 11.5;
        col = "#ededee";
        emphasized = true;
      } else if (this.hoveredId || this.selectedId) {
        const cid = this.hoveredId ?? this.selectedId!;
        const nb = this.adj.get(cid);
        if (nb?.has(n.id)) {
          vis = true;
          op = 0.9;
          fw = "500";
          fs = 11;
          col = "#c8c8cb";
        } else {
          op = 0.08;
        }
      }

      // 领域是布局的结构中心，标签默认就升一级（hover/拖拽等强调态走上面分支的样式）
      if (n.type === "domain" && !this.grabbing && !this.hoveredId && !this.selectedId) {
        fs = 12.5;
        fw = "600";
        col = "#ececee";
      }

      if (!this.grabbing && this.searchNeedle) {
        const hit = n.label.toLowerCase().includes(this.searchNeedle);
        if (hit) { vis = true; op = 1; fw = "600"; col = "#ededee"; emphasized = true; }
      }

      // 文字样式只在真正变化时才赋值：Pixi 的样式 setter 可能触发文本纹理
      // 重新栅格化，每帧对几百个标题重复赋同样的值纯属浪费，还会拖慢
      // 打开动画期间的帧率、加重顿挫。位置/缩放/透明度是廉价变换，照常每帧更新。
      const styleKey = `${fs}|${fw}|${col}`;
      if ((t as any)._styleKey !== styleKey) {
        (t as any)._styleKey = styleKey;
        t.style.fontSize = fs;
        t.style.fontWeight = fw;
        t.style.fill = col;
      }
      if (t.text !== n.label) t.text = n.label;
      const nr = n.size * 0.5 * this.display.nodeScale;
      t.position.set(n.x ?? 0, (n.y ?? 0) + nr + 4);
      t.scale.set(invZ);
      t.alpha = vis ? op * (emphasized ? 1 : zoomFade) : 0;
    }
  }

  /* ---- Hover / Select / Search ---- */

  private onNodeHover(id: string | null): void {
    if (this.grabbing) return;
    this.hoveredId = id;
    this.updateCursor();
    this.events.onHover(id);
  }

  private onNodeDown(n: SimNode, e: any): void {
    e.stopPropagation?.();
    this.grabbing = true;
    this.grabNode = n;
    this.hoveredId = null;
    this.pixiNodes.forEach((g) => { g.eventMode = "none"; });
    n._originX = n.x ?? 0;
    n._originY = n.y ?? 0;
    n.fx = n.x;
    n.fy = n.y;
    this.sim.alphaTarget(0.1);
    this.updateCursor();

    const startX = e.clientX ?? 0;
    const startY = e.clientY ?? 0;
    let dragged = false; // 超过阈值的位移视为拖动，收尾不触发选中（不弹预览抽屉）
    let ended = false;   // pointerup 与 pointercancel 只处理先到的一个

    const onMove = (ev: PointerEvent) => {
      if (!this.grabbing || !this.grabNode) return;
      const pt = this.screenToWorld(ev.clientX, ev.clientY);
      this.grabNode.fx = pt.x;
      this.grabNode.fy = pt.y;
      this.sim.tick();
      const dx = ev.clientX - startX;
      const dy = ev.clientY - startY;
      if (dx * dx + dy * dy > 25) dragged = true; // 位移 > 5px
    };

    const onUp = () => {
      if (ended) return;
      ended = true;
      if (this.grabNode) {
        this.grabNode.fx = null;
        this.grabNode.fy = null;
      }
      this.grabbing = false;
      this.grabNode = null;
      this.pixiNodes.forEach((g) => { g.eventMode = "static"; });
      this.sim.alphaTarget(0);
      this.updateCursor();
      if (!dragged) {
        // 纯点击才选中；拖动节点的松手不算点击
        this.events.onSelect(n.id);
        this.selectedId = n.id;
      }
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", onUp);
      window.removeEventListener("pointercancel", onUp);
    };

    window.addEventListener("pointermove", onMove);
    window.addEventListener("pointerup", onUp);
    // 移动端浏览器可能随时接管手势触发 pointercancel（不会跟着发 pointerup），
    // 不兜底的话节点会永远钉在手指位置、事件监听也清不掉
    window.addEventListener("pointercancel", onUp);
  }

  /** 统一管理光标：默认箭头 / 节点手型 / 拖节点手型 / 拖界面箭头 */
  private updateCursor(): void {
    const c = this.app.canvas as HTMLCanvasElement;
    if (this.grabbing) { c.style.cursor = "pointer"; return; }
    if (this.panning) { c.style.cursor = "default"; return; }
    if (this.hoveredId) { c.style.cursor = "pointer"; return; }
    c.style.cursor = "default";
  }

  select(id: string | null): void {
    this.selectedId = id;
    // 不移动相机，保持图谱在中心
  }

  getSelectedNode(): { id: string; label: string; type: string; domain: string; degree: number; refId?: string; summary?: string; updatedAt?: string } | null {
    if (!this.selectedId) return null;
    const n = this.nodeMap.get(this.selectedId);
    if (!n) return null;
    return { id: n.id, label: n.label, type: n.type, domain: n.domain, degree: n.degree, refId: n.refId, summary: n.summary, updatedAt: n.updatedAt };
  }

  search(q: string): void {
    this.searchNeedle = q.trim().toLowerCase();
    // 不移动相机，搜索只做高亮
  }

  /* ---- Camera ---- */

  private lerpCam(): void {
    if (!this.camAnimating) return;
    // 帧率无关的指数缓动：固定每帧 0.12 在掉帧时会一步跳很远——刚打开时
    // 引擎忙于建节点、首帧帧率不稳，动画就表现为顿挫。按 deltaMS 折算，
    // 无论帧率怎么波动，每秒推进量恒定、步长均匀。
    const k = 1 - Math.pow(0.88, this.app.ticker.deltaMS / 16.6667);
    this.cam.x += (this.camTarget.x - this.cam.x) * k;
    this.cam.y += (this.camTarget.y - this.cam.y) * k;
    this.cam.zoom += (this.camTarget.zoom - this.cam.zoom) * k;
    if (
      Math.abs(this.cam.x - this.camTarget.x) < 0.5 &&
      Math.abs(this.cam.y - this.camTarget.y) < 0.5 &&
      Math.abs(this.cam.zoom - this.camTarget.zoom) < 0.001
    ) {
      this.cam.x = this.camTarget.x;
      this.cam.y = this.camTarget.y;
      this.cam.zoom = this.camTarget.zoom;
      this.camAnimating = false;
    }
  }

  private camAnimateTo(x: number, y: number, zoom?: number): void {
    this.camTarget.x = x;
    this.camTarget.y = y;
    if (zoom !== undefined) this.camTarget.zoom = zoom;
    this.camAnimating = true;
  }

  fitView(pad = 50, instant = false): void {
    if (!this.simNodes.length) return;
    const w = this.app.screen.width;
    const h = this.app.screen.height;
    if (!w || !h) return;

    // 只调 zoom，相机固定在画布中心
    const cx = w / 2;
    const cy = h / 2;

    let x1 = Infinity, y1 = Infinity, x2 = -Infinity, y2 = -Infinity;
    for (const n of this.simNodes) {
      const nx = n.x ?? 0, ny = n.y ?? 0;
      x1 = Math.min(x1, nx); y1 = Math.min(y1, ny);
      x2 = Math.max(x2, nx); y2 = Math.max(y2, ny);
    }
    if (!isFinite(x1)) return;
    const gw = (x2 - x1) || 1;
    const gh = (y2 - y1) || 1;
    const z = Math.max(0.1, Math.min((w - pad * 2) / gw, (h - pad * 2) / gh, 2.5));

    // 相机对准节点包围盒中心（而非世界原点）：
    // 节点被拖离原点后，视口必须跟着包围盒走，否则被拖远的节点留在画面外。
    // 屏幕点 sx = cam.x + wx * zoom → 让包围盒中心落在屏幕中心：cam = 屏幕中心 - 中心点 * zoom
    const bcx = (x1 + x2) / 2;
    const bcy = (y1 + y2) / 2;
    this.camTarget.x = cx - bcx * z;
    this.camTarget.y = cy - bcy * z;
    this.camTarget.zoom = z;
    if (instant) {
      // 立即生效：页面进入/数据加载时直接落到适配视角，不播放缩放缓动
      this.cam.x = this.camTarget.x;
      this.cam.y = this.camTarget.y;
      this.cam.zoom = this.camTarget.zoom;
      this.camAnimating = false;
    } else {
      this.camAnimating = true;
    }
  }

  zoomBy(factor: number, cx?: number, cy?: number): void {
    this.userNavigated = true;
    const nz = Math.min(Math.max(this.camTarget.zoom * factor, 0.1), 5);
    if (cx !== undefined && cy !== undefined) {
      // 锚点必须基于 camTarget 而不是 cam：刚打开时 fitView 的缓动还在路上，
      // cam 一直在追目标——用 cam 算锚点等于把缩放中心定在一个移动点上，
      // 每格滚轮都换锚点，产生「刚打开缩放顿挫」。camTarget 在未动画时与 cam
      // 相等（行为不变），动画中则从目标状态平滑重定锚，缓动连贯不跳。
      const wx = (cx - this.camTarget.x) / this.camTarget.zoom;
      const wy = (cy - this.camTarget.y) / this.camTarget.zoom;
      this.camTarget.x = cx - wx * nz;
      this.camTarget.y = cy - wy * nz;
    }
    this.camTarget.zoom = nz;
    this.camAnimating = true;
  }

  private screenToWorld(sx: number, sy: number): { x: number; y: number } {
    const rect = (this.app.canvas as HTMLCanvasElement).getBoundingClientRect();
    const cx = sx - rect.left;
    const cy = sy - rect.top;
    return {
      x: (cx - this.cam.x) / this.cam.zoom,
      y: (cy - this.cam.y) / this.cam.zoom,
    };
  }

  /* ---- 事件绑定 ---- */

  private bindEvents(el: HTMLElement): void {
    const c = this.app.canvas as HTMLCanvasElement;
    let panMoved = false;
    // 触摸输入由下面的 touch 事件专门处理：移动端浏览器对触摸会同时派发
    // pointer 和 touch 两套事件，双路同时写相机（一路平移、一路捏合缩放）
    // 每帧互相打架，表现为捏合缩放时画面频闪、单指拖动速度翻倍。
    // 只排除 touch，鼠标/触控笔仍走 pointer 路径。
    c.addEventListener("pointerdown", (e: PointerEvent) => {
      if (e.pointerType === "touch") return;
      if (this.grabbing) return;
      this.panning = true;
      panMoved = false;
      this.panLast = { x: e.clientX, y: e.clientY };
      this.updateCursor();
    });

    window.addEventListener("pointermove", (e: PointerEvent) => {
      if (e.pointerType === "touch") return;
      this.lastMouse = { x: e.clientX, y: e.clientY };
      if (this.panning) {
        panMoved = true;
        this.userNavigated = true;
        this.cam.x += e.clientX - this.panLast.x;
        this.cam.y += e.clientY - this.panLast.y;
        this.camTarget.x = this.cam.x;
        this.camTarget.y = this.cam.y;
        this.panLast = { x: e.clientX, y: e.clientY };
        this.camAnimating = false;
      }
    });

    window.addEventListener("pointerup", (e: PointerEvent) => {
      if (e.pointerType === "touch") return;
      if (this.panning && !panMoved) {
        // 点击空白处，取消高亮
        this.hoveredId = null;
        this.selectedId = null;
        this.events.onSelect(null);
        this.events.onHover(null);
      }
      this.panning = false;
      this.updateCursor();
    });

    c.addEventListener("dblclick", () => this.fitView());

    c.addEventListener("wheel", (e: WheelEvent) => {
      // Ctrl/⌘+滚轮是浏览器页面缩放的标准手势，必须放行给浏览器——
      // 否则用户在画布上「缩放页面」时页面不缩放、图谱却在自己缩放，
      // 反复放大还会顶到 zoomBy 的上限造成「放大没反应」的假象
      if (e.ctrlKey || e.metaKey) return;
      e.preventDefault();
      const rect = c.getBoundingClientRect();
      const cx = e.clientX - rect.left;
      const cy = e.clientY - rect.top;
      const f = e.deltaY > 0 ? 0.9 : 1.1;
      this.zoomBy(f, cx, cy);
    }, { passive: false });

    c.addEventListener("pointerleave", () => { this.onNodeHover(null); });

    // Touch
    c.addEventListener("touchstart", (e: TouchEvent) => {
      // 手指落在节点上时，Pixi 的 pointerdown 先于 touchstart 触发 onNodeDown
      // 进入节点拖拽——此时绝不能再启动画布平移/捏合，否则拖节点和拖画布
      // 同时生效，节点以两倍速度飞离手指，表现为「移动端拖不动节点」。
      if (this.grabbing) {
        this.lastPinchDist = 0;
        return;
      }
      if (e.touches.length === 1) {
        this.panning = true;
        this.panLast = { x: e.touches[0].clientX, y: e.touches[0].clientY };
      } else if (e.touches.length === 2) {
        this.lastPinchDist = this.pinches(e.touches);
      }
    }, { passive: true });

    c.addEventListener("touchmove", (e: TouchEvent) => {
      e.preventDefault();
      if (e.touches.length === 1 && this.panning) {
        this.userNavigated = true;
        const t = e.touches[0];
        this.cam.x += t.clientX - this.panLast.x;
        this.cam.y += t.clientY - this.panLast.y;
        this.camTarget.x = this.cam.x;
        this.camTarget.y = this.cam.y;
        this.panLast = { x: t.clientX, y: t.clientY };
        this.camAnimating = false;
      } else if (e.touches.length === 2) {
        const d = this.pinches(e.touches);
        if (this.lastPinchDist) {
          // 以两指中点为缩放锚点，缩放跟随手指位置而不是画面中心
          const rect = c.getBoundingClientRect();
          const mx = (e.touches[0].clientX + e.touches[1].clientX) / 2 - rect.left;
          const my = (e.touches[0].clientY + e.touches[1].clientY) / 2 - rect.top;
          this.zoomBy(d / this.lastPinchDist, mx, my);
        }
        this.lastPinchDist = d;
      }
    }, { passive: false });

    c.addEventListener("touchend", (e: TouchEvent) => {
      // 两指捏合中抬起一指：剩余手指无缝转单指平移，而不是卡住不动
      if (e.touches.length === 1) {
        this.panning = true;
        this.panLast = { x: e.touches[0].clientX, y: e.touches[0].clientY };
        this.lastPinchDist = 0;
      } else {
        this.panning = false;
        this.lastPinchDist = 0;
      }
    });

    // Resize：容器尺寸变化与浏览器缩放（Ctrl+滚轮 / 系统缩放，devicePixelRatio 变化）都跟随自适应
    const ro = new ResizeObserver(() => {
      if (this.destroyed) return;
      const w = el.clientWidth;
      const h = el.clientHeight;
      if (w > 0 && h > 0) {
        // 浏览器缩放会改变 devicePixelRatio：初始化时只捕获了一次，不更新会导致画布发虚/内容被裁切
        const dpr = window.devicePixelRatio || 1;
        if (this.app.renderer.resolution !== dpr) {
          this.app.renderer.resolution = dpr;
        }
        this.app.renderer.resize(w, h);
        this.edgeCanvas.width = w * dpr;
        this.edgeCanvas.height = h * dpr;

        // 相机中心跟随容器尺寸：平移半个增量，图谱始终保持在可视区中央（cam 平滑跟随 camTarget）
        const dx = (w - this.lastW) / 2;
        const dy = (h - this.lastH) / 2;
        this.camTarget.x += dx;
        this.camTarget.y += dy;
        this.cam.x += dx;
        this.cam.y += dy;
        this.lastW = w;
        this.lastH = h;
      }
    });
    ro.observe(el);
    (this as any)._ro = ro;
  }

  private pinches(ts: TouchList): number {
    const dx = ts[0].clientX - ts[1].clientX;
    const dy = ts[0].clientY - ts[1].clientY;
    return Math.sqrt(dx * dx + dy * dy);
  }

  /* ---- 公共 API ---- */

  /**
   * 排斥力映射：
   * - 强度封顶 4000：更高强度只会让节点在平衡点附近过冲抖动，布局不变差也不更好；
   * - 作用范围随力度扩展（150 + 力度/25，封顶 1200）：「排斥力更强」体现为推得更开，
   *   而不是局部更猛——原 distanceMax 硬顶 200，超过一定力度后斥力完全不再起作用。
   */
  private chargeStrength(repulsion: number): number {
    return -Math.min(repulsion, 4000);
  }

  private chargeDistance(repulsion: number): number {
    return Math.min(1200, 150 + repulsion / 25);
  }

  setForces(f: ForcesConfig, alpha = 0.3): void {
    this.forces = f;
    if (!this.sim) return;
    const link = this.sim.force("link") as any;
    if (link) {
      link
        .distance((d: any) => this.linkDistance(d as SimEdge))
        .strength((d: any) => this.linkStrength(d as SimEdge));
    }
    const charge = this.sim.force("charge") as any;
    if (charge) {
      charge.strength(this.chargeStrength(f.repulsion));
      charge.distanceMax(this.chargeDistance(f.repulsion));
    }
    const center = this.sim.force("center") as any;
    if (center) center.strength(f.center / 200);
    this.sim.alpha(alpha);
  }

  setDisplay(d: DisplayConfig): void {
    this.display = d;
  }

  replayGrowth(): void {
    if (!this.sim) return;
    if (this.restoreTimer !== undefined) {
      window.clearTimeout(this.restoreTimer);
    }
    // 散开作为生长起点，再走与还原节点完全相同的平滑回位动画
    this.simNodes.forEach((n) => {
      n.x = (Math.random() - 0.5) * 300;
      n.y = (Math.random() - 0.5) * 300;
      n.vx = 0;
      n.vy = 0;
      n.fx = null;
      n.fy = null;
    });
    this.flyHome();
  }

  getStats(): { nodes: number; edges: number } {
    return { nodes: this.simNodes.length, edges: this.simEdges.length };
  }

  /** 用户是否手动缩放/拖动过相机（setData 会重置） */
  getUserNavigated(): boolean {
    return this.userNavigated;
  }

  destroy(): void {
    this.destroyed = true;
    if (this.growthTimer) clearTimeout(this.growthTimer);
    this.sim?.stop();
    (this as any)._ro?.disconnect();
    this.app.destroy(true, { children: true });
  }
}
