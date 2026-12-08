<script setup lang="ts">
withDefaults(defineProps<{
  label: string
  value: string | number
  hint?: string
  icon: string
  tone?: 'teal' | 'blue' | 'amber' | 'violet'
}>(), {
  tone: 'teal'
})
</script>

<template>
  <div class="stat-card sf-panel" :class="tone">
    <div class="stat-top">
      <span class="stat-label">{{ label }}</span>
      <span class="stat-icon">
        <el-icon :size="18"><component :is="icon" /></el-icon>
      </span>
    </div>
    <div class="stat-value">{{ value }}</div>
    <div v-if="hint" class="stat-hint">{{ hint }}</div>
  </div>
</template>

<style scoped>
.stat-card {
  padding: 18px 19px;
}
.stat-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.stat-label {
  color: var(--sf-muted);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.2px;
}
.stat-icon {
  display: grid;
  width: 32px;
  height: 32px;
  place-items: center;
  border-radius: 9px;
}
.teal .stat-icon { background: #e6f5f3; color: #0f766e; }
.blue .stat-icon { background: #eaf0ff; color: #3556b8; }
.amber .stat-icon { background: #fff4e5; color: #b45309; }
.violet .stat-icon { background: #f2edff; color: #6d48b8; }
.stat-value {
  margin-top: 14px;
  color: var(--sf-ink);
  font-size: 29px;
  font-weight: 750;
  letter-spacing: -0.8px;
  line-height: 1;
}
.stat-hint {
  margin-top: 10px;
  color: var(--sf-muted);
  font-size: 12px;
}
</style>
