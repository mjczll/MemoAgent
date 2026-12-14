<template>
  <div class="empty-hero" role="status">
    <div class="hero-art" aria-hidden="true">
      <!-- 日记：摊开的笔记本，一行字正在被虚线慢慢写下 -->
      <svg v-if="variant === 'diary'" class="art" viewBox="0 0 180 120" fill="none">
        <!-- 摊开的左右页 -->
        <path class="ink" d="M90 30 C 74 22, 46 20, 28 24 L 28 92 C 46 88, 74 90, 90 98" />
        <path class="ink" d="M90 30 C 106 22, 134 20, 152 24 L 152 92 C 134 88, 106 90, 90 98" />
        <path class="ink spine" d="M90 30 L 90 98" />
        <!-- 左页：已写的短行 -->
        <path class="faint" d="M40 44 H 72" />
        <path class="faint" d="M40 56 H 66" />
        <path class="faint" d="M40 68 H 74" />
        <!-- 右页：正在书写的虚线行（draw 动画） -->
        <path class="write" d="M100 46 H 140" />
        <path class="write write-2" d="M100 58 H 132" />
        <!-- 落笔处的一颗星尘 -->
        <circle class="star star-a" cx="146" cy="46" r="1.6" />
        <circle class="star star-b" cx="36" cy="86" r="1.2" />
        <circle class="star star-c" cx="156" cy="84" r="1.4" />
      </svg>

      <!-- 经验：三张宽版卡片沿对角线错开铺开，前景实卡，后两张虚线空卡 -->
      <svg v-else-if="variant === 'experience'" class="art" viewBox="0 0 180 120" fill="none">
        <!-- 后层两张虚线空卡，沿对角线铺开 -->
        <path class="slot" d="M28 30 h56 a5 5 0 0 1 5 5 v28 a5 5 0 0 1 -5 5 h-56 a5 5 0 0 1 -5 -5 v-28 a5 5 0 0 1 5 -5 Z" />
        <path class="slot slot-2" d="M60 42 h56 a5 5 0 0 1 5 5 v28 a5 5 0 0 1 -5 5 h-56 a5 5 0 0 1 -5 -5 v-28 a5 5 0 0 1 5 -5 Z" />
        <!-- 前景实卡：标题行 + 正文行 -->
        <g class="card-front">
          <path class="ink" d="M92 54 h56 a5 5 0 0 1 5 5 v28 a5 5 0 0 1 -5 5 h-56 a5 5 0 0 1 -5 -5 v-28 a5 5 0 0 1 5 -5 Z" />
          <path class="faint faint-title" d="M99 64 H 129" />
          <path class="faint" d="M99 73 H 137" />
          <path class="faint" d="M99 81 H 124" />
        </g>
        <!-- 铺开方向上的星尘 -->
        <circle class="star star-a" cx="24" cy="20" r="1.4" />
        <circle class="star star-b" cx="62" cy="30" r="1.2" />
        <circle class="star star-c" cx="158" cy="96" r="1.4" />
      </svg>

      <!-- 草稿：收件托盘空着，一张虚线纸张正缓缓落入 -->
      <svg v-else-if="variant === 'drafts'" class="art" viewBox="0 0 180 120" fill="none">
        <!-- 托盘：开口的 U 形 + 内部导流唇 -->
        <path class="ink tray" d="M40 76 V94 a5 5 0 0 0 5 5 h90 a5 5 0 0 0 5 -5 V76" />
        <path class="ink tray-lip" d="M40 76 h26 l9 11" />
        <path class="ink tray-lip" d="M140 76 h-26 l-9 11" />
        <!-- 正在落入托盘的虚线纸张 -->
        <g class="sheet">
          <path class="slot" d="M77 38 h26 a4 4 0 0 1 4 4 v18 a4 4 0 0 1 -4 4 h-26 a4 4 0 0 1 -4 -4 v-18 a4 4 0 0 1 4 -4 Z" />
          <path class="faint" d="M81 46 H 100" />
          <path class="faint" d="M81 54 H 96" />
        </g>
        <!-- 托盘沿口的星尘 -->
        <circle class="star star-a" cx="36" cy="62" r="1.3" />
        <circle class="star star-b" cx="148" cy="58" r="1.4" />
        <circle class="star star-c" cx="90" cy="18" r="1.2" />
      </svg>

      <!-- 知识：星座节点图，中央虚线节点等待连入 -->
      <svg v-else class="art" viewBox="0 0 180 120" fill="none">
        <!-- 星座连线（入场时描绘） -->
        <path class="constellation" d="M34 84 L 62 52 L 92 66 L 122 36" />
        <path class="constellation" d="M92 66 L 128 88" />
        <path class="constellation constellation-2" d="M62 52 L 48 28" />
        <!-- 实心星点 -->
        <circle class="node" cx="34" cy="84" r="2.6" />
        <circle class="node node-b" cx="62" cy="52" r="3.2" />
        <circle class="node" cx="122" cy="36" r="2.6" />
        <circle class="node node-c" cx="128" cy="88" r="2.2" />
        <circle class="node node-b" cx="48" cy="28" r="2.2" />
        <!-- 中央待连入的虚线节点（脉冲） -->
        <circle class="pending" cx="92" cy="66" r="7" />
        <circle class="pending-dot" cx="92" cy="66" r="1.6" />
        <!-- 远处零散星尘 -->
        <circle class="star star-a" cx="160" cy="24" r="1.4" />
        <circle class="star star-b" cx="20" cy="36" r="1.2" />
        <circle class="star star-c" cx="152" cy="100" r="1.3" />
      </svg>
    </div>

    <b class="hero-title">{{ title }}</b>
    <p v-if="hint" class="hero-hint">{{ hint }}</p>
    <div v-if="$slots.default" class="hero-actions">
      <slot />
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * EmptyHero —— 列表页专属空态。
 * 与 EmptyState（通用小空态）的区别：这里带一幅与内容语义呼应的单色线稿插画，
 * 配合星尘粒子背景，营造「Minimal Knowledge Archive」的氛围。
 * 全部使用 currentColor / CSS 变量，深浅主题自动适配。
 */
withDefaults(
  defineProps<{
    variant?: "diary" | "experience" | "knowledge" | "drafts";
    title: string;
    hint?: string;
  }>(),
  { variant: "diary" },
);
</script>

<style scoped>
.empty-hero {
  padding: 44px 24px 40px;
  border: 1px dashed var(--line-2);
  border-radius: var(--radius-lg);
  text-align: center;
  background:
    radial-gradient(ellipse 60% 70% at 50% 30%, var(--accent-soft), transparent 70%);
}

.hero-art {
  display: flex;
  justify-content: center;
  margin-bottom: 4px;
}

.art {
  width: 180px;
  height: 120px;
  color: var(--ink-2);
}

/* ---------- 笔画分层 ---------- */
.art .ink {
  stroke: currentColor;
  stroke-width: 1.5;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.art .faint {
  stroke: currentColor;
  stroke-width: 1.2;
  stroke-linecap: round;
  opacity: 0.28;
}

.art .spine {
  opacity: 0.45;
}

/* ---------- 日记：书写动画 ---------- */
.art .write {
  stroke: currentColor;
  stroke-width: 1.4;
  stroke-linecap: round;
  opacity: 0.65;
  stroke-dasharray: 4 5;
  animation: write-line 3.2s ease-in-out infinite;
}

.art .write-2 {
  animation-delay: 1.1s;
  opacity: 0.4;
}

@keyframes write-line {
  0%,
  100% {
    stroke-dashoffset: 0;
    opacity: 0.65;
  }
  50% {
    stroke-dashoffset: -18;
    opacity: 0.35;
  }
}

/* ---------- 经验：前景实卡与虚线空卡 ---------- */
.art .slot {
  stroke: currentColor;
  stroke-width: 1.4;
  stroke-linejoin: round;
  stroke-dasharray: 4 4;
  opacity: 0.55;
  animation: slot-breathe 4s ease-in-out infinite;
}

.art .slot-2 {
  animation-delay: 1.4s;
}

@keyframes slot-breathe {
  0%,
  100% {
    opacity: 0.55;
  }
  50% {
    opacity: 0.28;
  }
}

.art .card-front {
  animation: card-float 5s ease-in-out infinite;
}

@keyframes card-float {
  0%,
  100% {
    transform: translateY(0);
  }
  50% {
    transform: translateY(-3px);
  }
}

.art .faint-title {
  opacity: 0.55;
}

/* ---------- 草稿：落纸与托盘 ---------- */
.art .tray-lip {
  opacity: 0.5;
}

.art .sheet {
  animation: sheet-drop 4s ease-in-out infinite;
}

@keyframes sheet-drop {
  0%,
  100% {
    transform: translateY(0);
    opacity: 0.9;
  }
  55% {
    transform: translateY(9px);
    opacity: 0.55;
  }
  70% {
    transform: translateY(9px);
    opacity: 0.15;
  }
  85% {
    transform: translateY(0);
    opacity: 0.9;
  }
}

/* ---------- 知识：星座描绘与脉冲 ---------- */
.art .constellation {
  stroke: currentColor;
  stroke-width: 1.1;
  stroke-linecap: round;
  opacity: 0.4;
  stroke-dasharray: 140;
  stroke-dashoffset: 140;
  animation: draw-once 2.4s ease-out forwards;
}

.art .constellation-2 {
  animation-delay: 0.6s;
}

@keyframes draw-once {
  to {
    stroke-dashoffset: 0;
  }
}

.art .node {
  fill: currentColor;
  opacity: 0.75;
}

.art .node-b {
  animation: node-twinkle 3s ease-in-out infinite;
}

.art .node-c {
  animation: node-twinkle 3s ease-in-out infinite 1.4s;
}

@keyframes node-twinkle {
  0%,
  100% {
    opacity: 0.75;
  }
  50% {
    opacity: 0.3;
  }
}

.art .pending {
  stroke: currentColor;
  stroke-width: 1.3;
  stroke-dasharray: 3 3;
  animation: pending-pulse 3s ease-in-out infinite;
}

.art .pending-dot {
  fill: currentColor;
  opacity: 0.5;
}

@keyframes pending-pulse {
  0%,
  100% {
    opacity: 0.6;
    transform: scale(1);
    transform-origin: 92px 66px;
  }
  50% {
    opacity: 1;
    transform: scale(1.12);
    transform-origin: 92px 66px;
  }
}

/* ---------- 星尘点缀 ---------- */
.art .star {
  fill: currentColor;
}

.art .star-a {
  animation: star-twinkle 2.6s ease-in-out infinite;
}

.art .star-b {
  animation: star-twinkle 2.6s ease-in-out infinite 0.9s;
  opacity: 0.5;
}

.art .star-c {
  animation: star-twinkle 3.4s ease-in-out infinite 1.7s;
  opacity: 0.4;
}

@keyframes star-twinkle {
  0%,
  100% {
    opacity: 0.85;
  }
  50% {
    opacity: 0.15;
  }
}

/* ---------- 文案与动作 ---------- */
.hero-title {
  display: block;
  font-size: 14.5px;
  color: var(--ink);
  letter-spacing: 0.02em;
}

.hero-hint {
  margin: 7px 0 0;
  font-size: 12.5px;
  color: var(--mute);
}

.hero-actions {
  margin-top: 16px;
}

/* 尊重系统减少动态偏好：只保留静态线稿 */
@media (prefers-reduced-motion: reduce) {
  .art .write,
  .art .slot,
  .art .slot-2,
  .art .card-front,
  .art .sheet,
  .art .constellation,
  .art .node-b,
  .art .node-c,
  .art .pending,
  .art .star-a,
  .art .star-b,
  .art .star-c {
    animation: none;
  }

  .art .constellation {
    stroke-dashoffset: 0;
  }
}
</style>
