<template>
  <section class="simulation-variables" aria-label="试运行流程变量">
    <div class="simulation-variables-heading">
      <label>流程变量</label>
      <button type="button" :disabled="disabled" @click="toggleMode">
        {{ advanced ? '键值填写' : 'JSON 编辑' }}
      </button>
    </div>

    <div v-if="!advanced && branches.length" class="simulation-variable-branches" aria-label="选择要模拟的流程分支">
      <div class="simulation-variable-branches-heading">
        <span>选择要测试的分支</span>
        <span>自动填入示例值</span>
      </div>
      <div v-for="group in branches" :key="group.variable" class="simulation-variable-branch-group">
        <span class="simulation-variable-branch-name">{{ group.variable }}</span>
        <div class="simulation-variable-branch-options">
          <button
            v-for="(branch, index) in group.choices"
            :key="`${branch.operator}-${index}`"
            type="button"
            :disabled="disabled"
            :class="{ 'is-selected': isBranchSelected(branch) }"
            :aria-pressed="isBranchSelected(branch)"
            :title="`${branch.conditionLabel}，自动填入 ${group.variable}=${displayValue(branch.sampleValue)}`"
            @click="selectBranch(branch)"
          >
            <strong>{{ branch.label }}</strong>
            <span>{{ branch.conditionLabel }} → {{ group.variable }}={{ displayValue(branch.sampleValue) }}</span>
          </button>
        </div>
      </div>
    </div>

    <div v-if="!advanced && availableSuggestions.length" class="simulation-variable-suggestions">
      <span>条件变量</span>
      <button
        v-for="suggestion in availableSuggestions"
        :key="suggestion"
        type="button"
        :disabled="disabled"
        @click="addSuggestion(suggestion)"
      >{{ suggestion }}</button>
    </div>

    <template v-if="advanced">
      <el-input
        id="simulation-variables"
        :model-value="modelValue"
        type="textarea"
        :autosize="{ minRows: 2, maxRows: 5 }"
        placeholder='JSON 对象，例如 {"day": 4}'
        :disabled="disabled"
        @update:model-value="$emit('update:modelValue', $event)"
      />
      <p class="simulation-variables-hint">适合填写嵌套对象或数组。</p>
    </template>

    <template v-else>
      <div class="simulation-variable-list">
        <div v-for="(row, index) in rows" :key="row.id" class="simulation-variable-row">
          <el-input
            v-model="row.key"
            :disabled="disabled"
            :aria-label="`第 ${index + 1} 个变量名`"
            placeholder="变量名"
            @input="emitRows"
          />
          <span class="simulation-variable-equals">=</span>
          <el-input
            v-model="row.value"
            :disabled="disabled"
            :aria-label="`第 ${index + 1} 个变量值`"
            placeholder="变量值，例如 4"
            @input="emitRows"
            @keyup.enter="addRow"
          />
          <button
            type="button"
            class="simulation-variable-remove"
            :disabled="disabled"
            :aria-label="`删除变量 ${row.key || index + 1}`"
            @click="removeRow(index)"
          >×</button>
        </div>
      </div>
      <div class="simulation-variables-bottom">
        <button type="button" class="simulation-variable-add" :disabled="disabled" @click="addRow">
          <el-icon><CirclePlus /></el-icon>
          添加变量
        </button>
        <span v-if="duplicateKey" class="simulation-variable-error" role="alert">
          变量名“{{ duplicateKey }}”重复
        </span>
        <span v-else class="simulation-variables-hint">数字、布尔值和 null 自动识别</span>
      </div>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { CirclePlus } from '@element-plus/icons-vue'

const props = defineProps({
  modelValue: {
    type: String,
    default: '{}'
  },
  disabled: {
    type: Boolean,
    default: false
  },
  suggestions: {
    type: Array,
    default: () => []
  },
  branches: {
    type: Array,
    default: () => []
  }
})

const emit = defineEmits(['update:modelValue', 'valid-change'])

let nextRowId = 0
const advanced = ref(false)
const rows = ref(readRows(props.modelValue))
const availableSuggestions = computed(() => props.suggestions.filter(suggestion =>
  !rows.value.some(row => row.key.trim() === suggestion)))
const duplicateKey = computed(() => {
  const keys = rows.value.map(row => row.key.trim()).filter(Boolean)
  return keys.find((key, index) => keys.indexOf(key) !== index) || ''
})

watch(duplicateKey, key => emit('valid-change', !key), { immediate: true })
onMounted(() => emit('valid-change', !duplicateKey.value))

watch(() => props.modelValue, value => {
  if (!advanced.value && serializeRows(rows.value) !== value) {
    rows.value = readRows(value)
  }
})

function newRow(key = '', value = '') {
  return { id: nextRowId++, key, value }
}

function readRows(value) {
  try {
    const variables = JSON.parse(value || '{}')
    if (!variables || Array.isArray(variables) || typeof variables !== 'object') return [newRow()]
    const entries = Object.entries(variables).map(([key, item]) => {
      let text = typeof item === 'string' ? item : JSON.stringify(item)
      if (typeof item === 'string') {
        try {
          JSON.parse(item)
          text = JSON.stringify(item)
        } catch (error) {
          text = item
        }
      }
      return newRow(key, text ?? '')
    })
    return entries.length ? entries : [newRow()]
  } catch (error) {
    return [newRow()]
  }
}

function serializeRows(items) {
  const variables = {}
  items.forEach(row => {
    const key = row.key.trim()
    if (!key) return
    const value = row.value.trim()
    if (!value) {
      variables[key] = ''
      return
    }
    try {
      variables[key] = JSON.parse(value)
    } catch (error) {
      variables[key] = row.value
    }
  })
  return JSON.stringify(variables, null, 2)
}

function emitRows() {
  if (duplicateKey.value) return
  emit('update:modelValue', serializeRows(rows.value))
}

function addRow() {
  rows.value.push(newRow())
}

function addSuggestion(suggestion) {
  const blankRow = rows.value.find(row => !row.key.trim())
  if (blankRow) {
    blankRow.key = suggestion
  } else {
    rows.value.push(newRow(suggestion))
  }
  emitRows()
}

function selectBranch(branch) {
  const row = rows.value.find(item => item.key.trim() === branch.variable)
    || rows.value.find(item => !item.key.trim())
  if (row) {
    row.key = branch.variable
    row.value = editorValue(branch.sampleValue)
  } else {
    rows.value.push(newRow(branch.variable, editorValue(branch.sampleValue)))
  }
  emitRows()
}

function isBranchSelected(branch) {
  const row = rows.value.find(item => item.key.trim() === branch.variable)
  if (!row || !row.value.trim()) return false
  try {
    return Object.is(JSON.parse(row.value), branch.sampleValue)
  } catch (error) {
    return Object.is(row.value, branch.sampleValue)
  }
}

function editorValue(value) {
  if (typeof value !== 'string') return JSON.stringify(value)
  try {
    JSON.parse(value)
    return JSON.stringify(value)
  } catch (error) {
    return value
  }
}

function displayValue(value) {
  return typeof value === 'string' ? JSON.stringify(value) : String(value)
}

function removeRow(index) {
  rows.value.splice(index, 1)
  if (!rows.value.length) rows.value.push(newRow())
  emitRows()
}

function toggleMode() {
  if (advanced.value) {
    try {
      const variables = JSON.parse(props.modelValue || '{}')
      if (!variables || Array.isArray(variables) || typeof variables !== 'object') return
      rows.value = readRows(props.modelValue)
      advanced.value = false
      emit('valid-change', !duplicateKey.value)
    } catch (error) {
      return
    }
    return
  }
  advanced.value = true
  emit('valid-change', true)
}
</script>

<style scoped>
.simulation-variables-heading,
.simulation-variables-bottom,
.simulation-variable-row {
  display: flex;
  align-items: center;
}

.simulation-variables-heading {
  justify-content: space-between;
  margin: 0 0 7px;
}

.simulation-variables-heading label {
  color: var(--wf-text-regular, #606266);
  font-size: 12px;
  font-weight: 600;
}

.simulation-variables-heading button,
.simulation-variable-add {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 0;
  border: 0;
  background: transparent;
  color: var(--wf-primary, #409eff);
  font-size: 12px;
  cursor: pointer;
}

.simulation-variables-heading button:disabled,
.simulation-variable-add:disabled,
.simulation-variable-remove:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.simulation-variable-list {
  display: grid;
  gap: 7px;
}

.simulation-variable-suggestions {
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 24px;
  margin: -1px 0 6px;
}

.simulation-variable-suggestions > span {
  color: var(--wf-text-secondary, #909399);
  font-size: 11px;
}

.simulation-variable-branches {
  display: grid;
  gap: 8px;
  margin: 0 0 10px;
}

.simulation-variable-branches-heading,
.simulation-variable-branch-group {
  display: flex;
  align-items: center;
}

.simulation-variable-branches-heading {
  justify-content: space-between;
  color: var(--wf-text-secondary, #909399);
  font-size: 11px;
}

.simulation-variable-branch-group {
  align-items: flex-start;
  gap: 8px;
}

.simulation-variable-branch-name {
  flex: 0 0 42px;
  padding-top: 7px;
  color: var(--wf-text-regular, #606266);
  font-size: 12px;
  font-weight: 600;
}

.simulation-variable-branch-options {
  display: grid;
  flex: 1;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px;
}

.simulation-variable-branch-options button {
  display: flex;
  min-width: 0;
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
  padding: 7px 9px;
  border: 1px solid var(--wf-border-light, #dcdfe6);
  border-radius: 9px;
  background: var(--wf-bg-white, #fff);
  color: var(--wf-text-primary, #303133);
  text-align: left;
  cursor: pointer;
}

.simulation-variable-branch-options button:hover:not(:disabled),
.simulation-variable-branch-options button.is-selected {
  border-color: var(--wf-primary, #409eff);
  background: var(--wf-primary-light, #ecf5ff);
}

.simulation-variable-branch-options button:focus-visible {
  outline: 2px solid var(--wf-primary, #409eff);
  outline-offset: 1px;
}

.simulation-variable-branch-options button:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.simulation-variable-branch-options strong,
.simulation-variable-branch-options button > span {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.simulation-variable-branch-options strong {
  font-size: 12px;
  font-weight: 600;
}

.simulation-variable-branch-options button > span {
  color: var(--wf-text-secondary, #909399);
  font-size: 10px;
}

.simulation-variable-suggestions button {
  padding: 2px 8px;
  border: 1px solid rgba(64, 158, 255, 0.24);
  border-radius: 999px;
  background: var(--wf-primary-light, #ecf5ff);
  color: var(--wf-primary, #409eff);
  font-size: 11px;
  cursor: pointer;
}

.simulation-variable-suggestions button:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.simulation-variable-row {
  gap: 7px;
}

.simulation-variable-row :deep(.el-input) {
  flex: 1;
  min-width: 0;
}

.simulation-variable-row :deep(.el-input__wrapper) {
  min-height: 32px;
  border-radius: 8px;
  box-shadow: 0 0 0 1px var(--wf-border-light, #dcdfe6) inset;
}

.simulation-variable-row :deep(.el-input__wrapper:hover),
.simulation-variable-row :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px var(--wf-primary, #409eff) inset;
}

.simulation-variable-equals {
  color: var(--wf-text-secondary, #909399);
  font-size: 12px;
}

.simulation-variable-remove {
  width: 24px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--wf-text-secondary, #909399);
  font-size: 18px;
  cursor: pointer;
}

.simulation-variable-remove:hover:not(:disabled) {
  background: rgba(245, 108, 108, 0.1);
  color: var(--wf-danger, #f56c6c);
}

.simulation-variables-bottom {
  justify-content: space-between;
  gap: 8px;
  min-height: 23px;
  margin-top: 5px;
}

.simulation-variable-add {
  font-weight: 500;
}

.simulation-variables-hint,
.simulation-variable-error {
  color: var(--wf-text-secondary, #909399);
  font-size: 11px;
}

.simulation-variable-error {
  color: var(--wf-danger, #f56c6c);
}

.simulation-variables :deep(.el-textarea__inner) {
  min-height: 54px !important;
  padding: 8px 10px;
  border: 1px solid var(--wf-border-light, #dcdfe6);
  border-radius: 9px;
  background: var(--wf-bg-white, #fff);
  box-shadow: none;
  color: var(--wf-text-primary, #303133);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.5;
}

.simulation-variables-hint {
  margin: 4px 0 0;
}

:global(html.dark) .simulation-variable-row :deep(.el-input__wrapper) {
  background: rgba(255, 255, 255, 0.04);
  box-shadow: 0 0 0 1px var(--wf-border-color, #333) inset;
}

:global(html.dark) .simulation-variables :deep(.el-textarea__inner) {
  border-color: var(--wf-border-color, #333);
  background: rgba(255, 255, 255, 0.04);
}
</style>
