<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { adminApi, type MetricsResponse } from '../api/admin'
import { notifyError } from '../utils/error'

const DAYS = 7

const data = ref<MetricsResponse | null>(null)
const loading = ref(true)

const rows = computed(() => (data.value ? [...data.value.days].reverse() : []))

async function load() {
  loading.value = true
  try {
    data.value = await adminApi.metrics(DAYS)
  } catch (error) {
    notifyError(error)
  } finally {
    loading.value = false
  }
}

function money(value: number) {
  return value === 0 ? '¥0' : `¥${value.toFixed(4)}`
}

function seconds(ms: number) {
  return ms === 0 ? '—' : `${(ms / 1000).toFixed(1)} s`
}

function rate(value: number, finished: number) {
  return finished === 0 ? '—' : `${value.toFixed(1)}%`
}

function tokens(value: number) {
  return value.toLocaleString('zh-CN')
}

function dayLabel(date: string) {
  const [year, month, day] = date.split('-').map(Number)
  const today = new Date()
  const isToday = today.getFullYear() === year && today.getMonth() + 1 === month
    && today.getDate() === day
  return isToday ? '今天' : `${month} 月 ${day} 日`
}

onMounted(load)
</script>

<template>
  <div class="page">
    <section class="head">
      <p class="eyebrow">ADMIN · METRICS</p>
      <h1 class="serif">近 {{ DAYS }} 天运行概览</h1>
      <p class="lede muted">
        任务统计来自执行记录，模型用量与费用来自调用记录。
      </p>
    </section>

    <section v-if="loading" class="loading">
      <a-spin />
    </section>

    <template v-else-if="data">
      <section class="kpis">
        <article class="card kpi">
          <span class="kpi-label eyebrow">任务</span>
          <strong class="kpi-value mono">{{ tokens(data.summary.total) }}</strong>
          <span class="kpi-sub muted">{{ data.summary.finished }} 个已结束</span>
        </article>
        <article class="card kpi">
          <span class="kpi-label eyebrow">成功率</span>
          <strong class="kpi-value mono">
            {{ rate(data.summary.successRate, data.summary.finished) }}
          </strong>
          <span class="kpi-sub muted">
            {{ data.summary.succeeded }} 成功 · {{ data.summary.failed }} 失败 ·
            {{ data.summary.canceled }} 取消
          </span>
        </article>
        <article class="card kpi">
          <span class="kpi-label eyebrow">平均耗时</span>
          <strong class="kpi-value mono">{{ seconds(data.summary.avgDurationMs) }}</strong>
          <span class="kpi-sub muted">从创建到结束</span>
        </article>
        <article class="card kpi">
          <span class="kpi-label eyebrow">成本估算</span>
          <strong class="kpi-value mono">{{ money(data.summary.cost) }}</strong>
          <span class="kpi-sub muted">
            {{ tokens(data.summary.tokens) }} token · 退款 {{ data.summary.refunds }}
          </span>
        </article>
      </section>

      <section class="card table-card">
        <div class="table-head">
          <div>
            <h2 class="serif">按天明细</h2>
            <p class="muted table-note">成功率以已结束任务为分母；仍排队或执行中的只计入任务数。</p>
          </div>
          <span class="mono muted">{{ DAYS }} DAYS</span>
        </div>

        <div v-if="data.summary.total === 0" class="empty">
          <span class="serif">这 {{ DAYS }} 天还没有任务。</span>
          <span class="muted">生成一个应用后，这里会出现数字。</span>
        </div>

        <table v-else class="metrics">
          <thead>
            <tr>
              <th>日期</th>
              <th class="num">任务</th>
              <th class="num">成功率</th>
              <th class="num">平均耗时</th>
              <th class="num">token（入 / 出）</th>
              <th class="num">成本</th>
              <th class="num">退款</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="day in rows" :key="day.date">
              <td class="day">{{ dayLabel(day.date) }}</td>
              <td class="num mono">{{ day.total }}</td>
              <td class="num mono">{{ rate(day.successRate, day.finished) }}</td>
              <td class="num mono">{{ seconds(day.avgDurationMs) }}</td>
              <td class="num mono">
                {{ tokens(day.promptTokens) }} / {{ tokens(day.completionTokens) }}
              </td>
              <td class="num mono">{{ money(day.cost) }}</td>
              <td class="num mono">{{ day.refunds }}</td>
            </tr>
          </tbody>
        </table>
      </section>

      <p class="pricing muted">
        模型费用按调用日、实际用量和模型阶梯原价估算，包含需求澄清。旧任务按输入
        {{ data.pricing.inputPricePer1k }} 元 / 千 token、输出 {{ data.pricing.outputPricePer1k }} 元 / 千 token 估算。
      </p>
    </template>
  </div>
</template>

<style scoped>
.head {
  margin-bottom: 32px;
}

.head h1 {
  margin: 6px 0 10px;
  font-size: 30px;
  line-height: 1.35;
}

.lede {
  margin: 0;
  max-width: 560px;
}

.loading {
  display: grid;
  place-items: center;
  padding: 80px 0;
}

.kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 20px;
}

.kpi {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 18px 18px 16px;
}

.kpi-label {
  letter-spacing: 0.16em;
}

.kpi-value {
  font-size: 26px;
  font-weight: 600;
  line-height: 1.2;
  color: var(--ink);
}

.kpi-sub {
  font-size: 11px;
  line-height: 1.5;
}

.table-card {
  padding: 22px 22px 10px;
}

.table-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
}

.table-head h2 {
  margin: 0 0 4px;
  font-size: 17px;
}

.table-note {
  margin: 0;
  font-size: 11px;
}

.metrics {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

.metrics th,
.metrics td {
  padding: 11px 8px;
  border-top: 1px solid var(--line);
  text-align: left;
  white-space: nowrap;
}

.metrics th {
  color: var(--ink-3);
  font-weight: 400;
  font-size: 11px;
  letter-spacing: 0.04em;
}

.metrics tbody tr:hover {
  background: var(--fill-field);
}

.metrics .num {
  text-align: right;
}

.metrics .day {
  color: var(--ink-2);
}

.empty {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 32px 8px 26px;
  font-size: 13px;
}

.pricing {
  margin: 12px 2px 0;
  font-size: 11px;
}

@media (max-width: 760px) {
  .kpis {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .table-card {
    overflow-x: auto;
  }
}
</style>
