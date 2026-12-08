import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  listAllItems,
  listAllMerchants,
  listAllSkus,
  listAllWarehouses,
  listBrands,
  listCategories
} from '@/api/wms'
import type { Item, ItemBrand, ItemCategory, Merchant, Sku, Warehouse } from '@/types'

export const useMetaStore = defineStore('meta', () => {
  const warehouses = ref<Warehouse[]>([])
  const items = ref<Item[]>([])
  const skus = ref<Sku[]>([])
  const merchants = ref<Merchant[]>([])
  const categories = ref<ItemCategory[]>([])
  const brands = ref<ItemBrand[]>([])

  const warehouseMap = computed(() => new Map(warehouses.value.map(item => [item.id, item])))
  const itemMap = computed(() => new Map(items.value.map(item => [item.id, item])))
  const skuMap = computed(() => new Map(skus.value.map(item => [item.id, item])))
  const merchantMap = computed(() => new Map(merchants.value.map(item => [item.id, item])))
  const categoryMap = computed(() => new Map(categories.value.map(item => [item.id, item])))
  const brandMap = computed(() => new Map(brands.value.map(item => [item.id, item])))

  const skuOptions = computed(() => skus.value.map(sku => {
    const item = itemMap.value.get(sku.itemId)
    return {
      ...sku,
      itemName: item?.itemName || '未命名物料',
      itemCode: item?.itemCode || ''
    }
  }))

  const customerOptions = computed(() => merchants.value.filter(item => item.merchantType === 1 || item.merchantType === 3))
  const supplierOptions = computed(() => merchants.value.filter(item => item.merchantType === 2 || item.merchantType === 3))

  let warehousePromise: Promise<void> | null = null
  let itemPromise: Promise<void> | null = null
  let skuPromise: Promise<void> | null = null
  let merchantPromise: Promise<void> | null = null
  let categoryPromise: Promise<void> | null = null
  let brandPromise: Promise<void> | null = null

  async function ensureWarehouses(force = false) {
    if (!force && warehouses.value.length) return
    if (!force && warehousePromise) return warehousePromise
    warehousePromise = listAllWarehouses().then(res => {
      warehouses.value = res.data || []
    }).finally(() => { warehousePromise = null })
    return warehousePromise
  }

  async function ensureItems(force = false) {
    if (!force && items.value.length) return
    if (!force && itemPromise) return itemPromise
    itemPromise = listAllItems().then(res => {
      items.value = res.data || []
    }).finally(() => { itemPromise = null })
    return itemPromise
  }

  async function ensureSkus(force = false) {
    if (!force && skus.value.length) return
    if (!force && skuPromise) return skuPromise
    skuPromise = listAllSkus().then(res => {
      skus.value = res.data || []
    }).finally(() => { skuPromise = null })
    return skuPromise
  }

  async function ensureMerchants(force = false) {
    if (!force && merchants.value.length) return
    if (!force && merchantPromise) return merchantPromise
    merchantPromise = listAllMerchants().then(res => {
      merchants.value = res.data || []
    }).finally(() => { merchantPromise = null })
    return merchantPromise
  }

  async function ensureCategories(force = false) {
    if (!force && categories.value.length) return
    if (!force && categoryPromise) return categoryPromise
    categoryPromise = listCategories().then(res => {
      categories.value = res.data || []
    }).finally(() => { categoryPromise = null })
    return categoryPromise
  }

  async function ensureBrands(force = false) {
    if (!force && brands.value.length) return
    if (!force && brandPromise) return brandPromise
    brandPromise = listBrands().then(res => {
      brands.value = res.data || []
    }).finally(() => { brandPromise = null })
    return brandPromise
  }

  async function ensureBasics(force = false) {
    await Promise.all([
      ensureWarehouses(force),
      ensureItems(force),
      ensureSkus(force),
      ensureMerchants(force),
      ensureCategories(force),
      ensureBrands(force)
    ])
  }

  return {
    warehouses,
    items,
    skus,
    merchants,
    categories,
    brands,
    warehouseMap,
    itemMap,
    skuMap,
    merchantMap,
    categoryMap,
    brandMap,
    skuOptions,
    customerOptions,
    supplierOptions,
    ensureWarehouses,
    ensureItems,
    ensureSkus,
    ensureMerchants,
    ensureCategories,
    ensureBrands,
    ensureBasics
  }
})
