<script setup lang="ts">
import type { PillType } from '@/utils/labels'

withDefaults(defineProps<{
  label: string
  type?: PillType
}>(), {
  type: 'info'
})
</script>

<template>
  <span class="sf-status-pill" :class="type">{{ label }}</span>
</template>
