<script setup lang="ts">
import PageHeader from '@/components/PageHeader.vue'
import BrandMark from '@/components/BrandMark.vue'

const stack = [
  ['Vue 3', '组合式 API 与 TypeScript'],
  ['Vite', '本地开发与生产构建'],
  ['Element Plus', '企业级交互组件'],
  ['Pinia', '登录态与主数据缓存'],
  ['Axios', '真实 HTTP API 适配层'],
  ['ECharts', '库存与出库状态可视化']
]

const backend = [
  ['冻结版本', '43f98b4db68d7707e612a0a2b037bb1e2ceb65b4'],
  ['验收标签', 's1-core-accepted-43f98b4'],
  ['接口方式', 'Sa-Token Bearer Token + REST API'],
  ['数据库', 'MySQL 5.7 隔离演示库'],
  ['核心能力', '库存预占、确认核销、取消释放、聚合对账']
]
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="关于系统"
      subtitle="StockFlow WMS 是一套面向中小企业的库存协同与出库一致性演示系统。"
    />

    <div class="about-hero sf-panel">
      <div class="hero-brand">
        <BrandMark />
        <div class="hero-version">v1.0.0 <span>本地演示版</span></div>
      </div>
      <div class="hero-copy">
        <h2>让库存承诺可计算、可追踪、可核销。</h2>
        <p>
          StockFlow WMS 将仓储单据与库存预占放在同一条业务链路中：创建出库单即锁定可用库存，
          确认出库核销预占，取消出库释放预占。所有变化均沉淀为可对账的库存流水。
        </p>
      </div>
      <div class="hero-mark">S1</div>
    </div>

    <div class="about-grid">
      <section class="sf-panel info-panel">
        <h3>前端技术栈</h3>
        <div class="stack-list">
          <div v-for="item in stack" :key="item[0]" class="stack-item">
            <span class="stack-name">{{ item[0] }}</span>
            <span class="stack-desc">{{ item[1] }}</span>
          </div>
        </div>
      </section>

      <section class="sf-panel info-panel">
        <h3>后端对接</h3>
        <div class="meta-list">
          <div v-for="item in backend" :key="item[0]" class="meta-row">
            <span>{{ item[0] }}</span>
            <strong :class="{ mono: item[0] === '冻结版本' || item[0] === '验收标签' }">{{ item[1] }}</strong>
          </div>
        </div>
      </section>

      <section class="sf-panel info-panel license-panel">
        <h3>开源归属与许可</h3>
        <p>
          本前端为独立实现，未复制 RuoYi-WMS 官方前端源码、组件、样式或图片资源。
          后端继续归属于 RuoYi-WMS 项目，遵循其修改版 Apache License 2.0。
        </p>
        <p>
          上游许可证对“其前端 LOGO/版权信息”的保留要求不适用于本独立前端；本项目保留
          <code>LICENSE</code> 与 <code>NOTICE.md</code>，并在本页说明归属关系。
        </p>
        <div class="license-actions">
          <a href="/LICENSE" target="_blank" rel="noreferrer">查看 LICENSE</a>
          <span>·</span>
          <a href="/NOTICE.md" target="_blank" rel="noreferrer">查看 NOTICE</a>
          <span>·</span>
          <a href="https://www.apache.org/licenses/LICENSE-2.0" target="_blank" rel="noreferrer">Apache License 2.0</a>
          <span>·</span>
          <span>仅限单租户本地演示</span>
        </div>
      </section>

      <section class="sf-panel info-panel">
        <h3>能力边界</h3>
        <ul class="boundary-list">
          <li>支持入库、出库、移库、盘库、库存查询与流水。</li>
          <li>支持创建出库单预占、确认核销、取消释放。</li>
          <li>不支持部分出库、自动释放、批次效期等非目标能力。</li>
          <li>前端为演示实现，不作为正式验收成果；后端为冻结验收版本。</li>
        </ul>
      </section>
    </div>
  </div>
</template>

<style scoped>
.about-hero {
  position: relative;
  display: grid;
  grid-template-columns: 220px 1fr 80px;
  gap: 28px;
  align-items: center;
  overflow: hidden;
  margin-bottom: 14px;
  padding: 28px 30px;
}

.hero-brand {
  align-self: stretch;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding-right: 24px;
  border-right: 1px solid var(--sf-border);
}

.hero-version {
  color: var(--sf-muted);
  font-family: Consolas, monospace;
  font-size: 11px;
}

.hero-version span {
  margin-left: 5px;
  color: #a1adb9;
  font-family: inherit;
  font-size: 9px;
}

.hero-copy h2 {
  color: var(--sf-ink);
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.5px;
}

.hero-copy p {
  max-width: 700px;
  margin-top: 11px;
  color: var(--sf-muted);
  font-size: 12px;
  line-height: 1.8;
}

.hero-mark {
  display: grid;
  width: 66px;
  height: 66px;
  place-items: center;
  border-radius: 18px;
  background: #0f172a;
  color: #5eead4;
  font-size: 21px;
  font-weight: 750;
  letter-spacing: -0.6px;
}

.about-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.info-panel {
  padding: 21px 22px;
}

.info-panel h3 {
  color: var(--sf-ink);
  font-size: 14px;
  font-weight: 700;
}

.stack-list {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
  margin-top: 15px;
}

.stack-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 11px 0;
  border-bottom: 1px solid #f1f4f7;
}

.stack-name {
  color: #334155;
  font-size: 12px;
  font-weight: 600;
}

.stack-desc {
  color: var(--sf-muted);
  font-size: 10px;
}

.meta-list {
  margin-top: 12px;
}

.meta-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  padding: 10px 0;
  border-bottom: 1px solid #f1f4f7;
}

.meta-row:last-child {
  border-bottom: 0;
}

.meta-row span {
  flex: none;
  color: var(--sf-muted);
  font-size: 11px;
}

.meta-row strong {
  color: #334155;
  font-size: 11px;
  font-weight: 600;
  text-align: right;
  word-break: break-all;
}

.meta-row strong.mono {
  font-family: Consolas, monospace;
  font-size: 10px;
}

.license-panel p {
  margin-top: 12px;
  color: #5f7085;
  font-size: 11px;
  line-height: 1.8;
}

.license-panel code {
  padding: 1px 4px;
  border-radius: 3px;
  background: #f2f5f7;
  color: #35506c;
  font-family: Consolas, monospace;
  font-size: 10px;
}

.license-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 16px;
  color: #a1adb9;
  font-size: 10px;
}

.license-actions a {
  color: var(--sf-accent-dark);
  font-weight: 600;
}

.boundary-list {
  margin: 14px 0 0;
  padding-left: 16px;
  color: #5f7085;
  font-size: 11px;
  line-height: 2;
}

@media (max-width: 900px) {
  .about-hero { grid-template-columns: 1fr; }
  .hero-brand { flex-direction: row; align-items: center; padding-right: 0; padding-bottom: 16px; border-right: 0; border-bottom: 1px solid var(--sf-border); }
  .hero-mark { display: none; }
  .about-grid { grid-template-columns: 1fr; }
}
</style>
