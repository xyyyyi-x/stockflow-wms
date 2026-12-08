<script setup lang="ts">
withDefaults(defineProps<{
  compact?: boolean
  light?: boolean
}>(), {
  compact: false,
  light: false
})
</script>

<template>
  <div class="brand" :class="{ compact, light }">
    <svg class="brand-mark" viewBox="0 0 48 48" aria-hidden="true">
      <rect x="1" y="1" width="46" height="46" rx="12" fill="currentColor" />
      <path d="M11 18.5 24 11l13 7.5v5.8L24 31.5 11 24.3v-5.8Z" fill="#2dd4bf" />
      <path d="M11 29.2 24 36.4l13-7.2v5.7L24 42l-13-7.1v-5.7Z" fill="#f8fafc" opacity=".94" />
      <path d="M24 31v9.5" stroke="#2dd4bf" stroke-width="2.4" stroke-linecap="round" />
    </svg>
    <div v-if="!compact" class="brand-copy">
      <div class="brand-name">StockFlow</div>
      <div class="brand-sub">WMS · 智仓库存</div>
    </div>
  </div>
</template>

<style scoped>
.brand {
  display: flex;
  align-items: center;
  gap: 11px;
  color: #0c1624;
}
.brand.light {
  color: #e6edf6;
}
.brand-mark {
  width: 38px;
  height: 38px;
  flex: none;
}
.brand-copy {
  min-width: 0;
}
.brand-name {
  font-size: 17px;
  font-weight: 750;
  letter-spacing: -0.4px;
  line-height: 1.1;
}
.brand-sub {
  margin-top: 3px;
  color: #7c8ba1;
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 1.2px;
  text-transform: uppercase;
}
.brand.light .brand-sub {
  color: #73839a;
}
.brand.compact .brand-mark {
  width: 34px;
  height: 34px;
}
</style>
