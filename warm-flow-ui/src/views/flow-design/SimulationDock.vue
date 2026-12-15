<template>
  <div class="simulation-dock" :class="{ 'is-running': sessionActive }" @pointerdown.stop>
    <div class="simulation-dock-header">
      <span class="simulation-dock-mark"><el-icon><VideoPlay /></el-icon></span>
      <div class="simulation-dock-title">
        <strong>流程试运行</strong>
        <span>当前草稿 · 不保存</span>
      </div>
      <button type="button" class="simulation-dock-close" :disabled="loading" aria-label="退出试运行" @click="$emit('close')">×</button>
    </div>

    <template v-if="!sessionActive">
      <SimulationVariables
        :model-value="variablesText"
        :disabled="loading"
        :suggestions="variableSuggestions"
        :branches="variableBranches"
        @update:model-value="$emit('update:variablesText', $event)"
        @valid-change="variablesValid = $event"
      />
      <div v-if="error" class="simulation-dock-error">{{ error }}</div>
      <div class="simulation-dock-actions">
        <span>从开始节点执行真实流转</span>
        <el-button type="primary" :loading="loading" :disabled="!variablesValid" @click="$emit('start')">开始流转</el-button>
      </div>
    </template>

    <template v-else>
      <div v-if="error && result?.success" class="simulation-dock-error simulation-dock-error--running">
        {{ error }}
      </div>
      <div v-if="loading" class="simulation-dock-message is-loading">
        <el-icon class="is-loading"><Loading /></el-icon>
        <span>正在执行流程…</span>
      </div>
      <template v-else-if="result?.success">
        <div v-if="result.pendingNodes?.length" class="simulation-dock-current">
          <span class="simulation-current-indicator"></span>
          <div class="simulation-current-copy">
            <span>等待办理</span>
            <strong>{{ result.pendingNodes.map(nodeLabel).join('、') }}</strong>
          </div>
          <span class="simulation-current-hint">{{ autoRunning ? '自动流转中…' : '处理中…' }}</span>
        </div>
        <div v-else class="simulation-dock-message is-finished">
          <el-icon><CircleCheckFilled /></el-icon>
          <span>流程已完成</span>
        </div>
        <div class="simulation-dock-footer">
          <span>已流转 {{ result.trace?.length || 0 }} 步</span>
          <button type="button" :disabled="loading" @click="$emit('reset')">重新开始</button>
          <button type="button" :disabled="loading" @click="$emit('close')">退出</button>
        </div>
      </template>
      <div v-else-if="error" class="simulation-dock-error simulation-dock-error--running">
        <span>{{ error }}</span>
        <button type="button" @click="$emit('reset')">重新开始</button>
      </div>
    </template>
  </div>
</template>

<script setup>
import { CircleCheckFilled, Loading, VideoPlay } from '@element-plus/icons-vue'
import SimulationVariables from './SimulationVariables.vue'
import { computed, ref } from 'vue'

const props = defineProps({
  variablesText: {
    type: String,
    default: '{}'
  },
  loading: {
    type: Boolean,
    default: false
  },
  error: {
    type: String,
    default: ''
  },
  result: {
    type: Object,
    default: null
  },
  sessionActive: {
    type: Boolean,
    default: false
  },
  autoRunning: {
    type: Boolean,
    default: false
  },
  nodes: {
    type: Array,
    default: () => []
  },
  edges: {
    type: Array,
    default: () => []
  }
})

const variablesValid = ref(true)
const comparisonOperators = {
  gt: '>',
  ge: '≥',
  eq: '=',
  ne: '≠',
  lt: '<',
  le: '≤'
}
const variableBranches = computed(() => {
  const groups = new Map()
  const nodeNames = new Map(props.nodes.map(node => [node.id, node.text?.value || node.id]))

  props.edges.forEach(edge => {
    const match = String(edge.properties?.skipCondition || '')
      .match(/^(gt|ge|eq|ne|lt|le)@@([A-Za-z][A-Za-z0-9_]*)\|(.+)$/)
    if (!match) return

    const [, operator, variable, rawValue] = match
    const conditionValue = parseConditionValue(rawValue)
    const sampleValue = getSampleValue(operator, conditionValue)
    if (sampleValue === undefined) return

    const targetName = nodeNames.get(edge.targetNodeId)
    const edgeName = edge.text?.value || edge.properties?.skipName
    const choice = {
      variable,
      operator: comparisonOperators[operator],
      conditionValue,
      sampleValue,
      conditionLabel: `${variable} ${comparisonOperators[operator]} ${displayConditionValue(conditionValue)}`,
      label: targetName || edgeName || `${variable} ${comparisonOperators[operator]} ${rawValue}`
    }
    const choices = groups.get(variable) || []
    const duplicate = choices.some(item => item.label === choice.label
      && item.operator === choice.operator
      && Object.is(item.conditionValue, choice.conditionValue)
      && Object.is(item.sampleValue, choice.sampleValue))
    if (!duplicate) choices.push(choice)
    groups.set(variable, choices)
  })

  return [...groups].map(([variable, choices]) => ({ variable, choices }))
})
const variableSuggestions = computed(() => [...new Set(props.edges
  .map(edge => edge.properties?.skipCondition || '')
  .map(condition => condition.match(/^(?:eq|ne|gt|ge|lt|le)@@([A-Za-z][A-Za-z0-9_]*)\|/)?.[1])
  .filter(variable => variable && !variableBranches.value.some(group => group.variable === variable)))])

defineEmits(['close', 'start', 'reset', 'update:variablesText'])

function nodeLabel(nodeCode) {
  return props.nodes.find(item => item.id === nodeCode)?.text?.value || nodeCode
}

function parseConditionValue(value) {
  try {
    const parsed = JSON.parse(value)
    if (parsed === null || ['string', 'number', 'boolean'].includes(typeof parsed)) return parsed
    return undefined
  } catch (error) {
    return value
  }
}

function displayConditionValue(value) {
  return typeof value === 'string' ? JSON.stringify(value) : String(value)
}

function getSampleValue(operator, conditionValue) {
  if (['gt', 'ge', 'lt', 'le'].includes(operator)) {
    if (typeof conditionValue !== 'number' || !Number.isFinite(conditionValue)) return undefined
    const step = Math.max(1, Math.abs(conditionValue) * Number.EPSILON * 2)
    const sample = operator === 'gt' ? conditionValue + step
      : operator === 'lt' ? conditionValue - step
        : conditionValue
    if (!Number.isFinite(sample)) return undefined
    if (operator === 'gt' && sample <= conditionValue) return undefined
    if (operator === 'lt' && sample >= conditionValue) return undefined
    return sample
  }
  if (operator === 'eq') return conditionValue === null ? undefined : conditionValue
  if (typeof conditionValue === 'number' && Number.isFinite(conditionValue)) {
    const greater = conditionValue + 1
    if (Number.isFinite(greater) && greater !== conditionValue) return greater
    const lesser = conditionValue - 1
    return Number.isFinite(lesser) && lesser !== conditionValue ? lesser : undefined
  }
  if (typeof conditionValue === 'string') return conditionValue === '__other__' ? '__other_1__' : '__other__'
  if (typeof conditionValue === 'boolean') return !conditionValue
  if (conditionValue === null) return true
  return undefined
}
</script>

<style scoped>
.simulation-dock {
  position: absolute;
  z-index: 12;
  left: 88px;
  bottom: 24px;
  width: 440px;
  max-width: calc(100% - 112px - var(--wf-canvas-inset, 0px));
  padding: 14px 16px 12px;
  border: 1px solid var(--wf-border-lighter, #ebeef5);
  border-radius: 14px;
  background: var(--wf-bg-white, #fff);
  box-shadow: 0 10px 30px rgba(29, 33, 41, 0.12), 0 2px 6px rgba(29, 33, 41, 0.05);
  color: var(--wf-text-primary, #303133);
  font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "Helvetica Neue", "Microsoft YaHei", sans-serif;
  -webkit-font-smoothing: antialiased;
}

.simulation-dock-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.simulation-dock-mark {
  display: grid;
  width: 30px;
  height: 30px;
  flex: 0 0 30px;
  place-items: center;
  border-radius: 9px;
  background: var(--wf-primary-light, #ecf5ff);
  color: var(--wf-primary, #409eff);
  font-size: 16px;
}

.simulation-dock-title {
  display: flex;
  flex: 1;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.simulation-dock-title strong {
  font-size: 14px;
  font-weight: 600;
}

.simulation-dock-title span,
.simulation-dock-actions > span,
.simulation-dock-footer > span {
  color: var(--wf-text-secondary, #909399);
  font-size: 12px;
}

.simulation-dock-close {
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--wf-text-secondary, #909399);
  font-size: 20px;
  line-height: 1;
  cursor: pointer;
}

.simulation-dock-close:hover:not(:disabled) {
  background: var(--wf-fill-light, #f5f7fa);
  color: var(--wf-text-primary, #303133);
}

.simulation-dock-close:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.simulation-dock-actions,
.simulation-dock-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 10px;
}

.simulation-dock-actions :deep(.el-button) {
  height: 32px;
  padding: 0 14px;
  border-radius: 9px;
}

.simulation-dock-current {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 11px;
  border: 1px solid rgba(64, 158, 255, 0.18);
  border-radius: 10px;
  background: var(--wf-primary-lighter, #f0f7ff);
}

.simulation-current-indicator {
  width: 9px;
  height: 9px;
  flex: 0 0 9px;
  border-radius: 50%;
  background: var(--wf-primary, #409eff);
  box-shadow: 0 0 0 4px rgba(64, 158, 255, 0.12);
  animation: simulation-indicator-pulse 1.8s ease-in-out infinite;
}

.simulation-current-copy {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.simulation-current-copy > span {
  color: var(--wf-text-secondary, #909399);
  font-size: 11px;
}

.simulation-current-copy strong {
  overflow: hidden;
  color: var(--wf-text-primary, #303133);
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.simulation-current-hint {
  color: var(--wf-primary, #409eff);
  font-size: 11px;
  white-space: nowrap;
}

.simulation-dock-message {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 38px;
  color: var(--wf-text-regular, #606266);
  font-size: 13px;
}

.simulation-dock-message.is-finished {
  color: var(--wf-success, #67c23a);
  font-weight: 600;
}

.simulation-dock-footer {
  justify-content: flex-start;
  padding-top: 8px;
  border-top: 1px solid var(--wf-border-lighter, #ebeef5);
}

.simulation-dock-footer > span {
  flex: 1;
}

.simulation-dock-footer button,
.simulation-dock-error button {
  padding: 4px 7px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--wf-primary, #409eff);
  font-size: 12px;
  cursor: pointer;
}

.simulation-dock-footer button:hover:not(:disabled),
.simulation-dock-error button:hover {
  background: var(--wf-primary-light, #ecf5ff);
}

.simulation-dock-footer button:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.simulation-dock-error {
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(245, 108, 108, 0.1);
  color: var(--wf-danger, #f56c6c);
  font-size: 12px;
  line-height: 1.5;
}

.simulation-dock-error--running {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}

.simulation-dock-error--running > span {
  min-width: 0;
}

@keyframes simulation-indicator-pulse {
  0%, 100% { box-shadow: 0 0 0 4px rgba(64, 158, 255, 0.12); }
  50% { box-shadow: 0 0 0 7px rgba(64, 158, 255, 0.05); }
}

:global(html.dark) .simulation-dock {
  border-color: var(--wf-border-color, #333333);
  background: var(--wf-bg-white, #1f2937);
  box-shadow: 0 12px 32px rgba(0, 0, 0, 0.34);
}

:global(html.dark) .simulation-dock-current {
  border-color: rgba(64, 158, 255, 0.28);
  background: rgba(64, 158, 255, 0.1);
}

@media (max-width: 768px) {
  .simulation-dock {
    right: 12px;
    bottom: 12px;
    left: 12px;
    width: auto;
    max-width: none;
  }

  .simulation-current-hint {
    max-width: 100px;
    white-space: normal;
  }
}
</style>
