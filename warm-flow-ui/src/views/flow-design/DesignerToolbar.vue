<template>
  <div class="design-toolbar" role="toolbar" aria-label="流程画布工具">
    <div class="toolbar-group" v-if="embedded">
      <el-button class="toolbar-simulation" icon="VideoPlay" :class="{ 'is-active': simulationVisible }"
                 :aria-pressed="simulationVisible" :disabled="simulationLoading" @click="$emit('simulate')">
        {{ simulationActive ? '退出试运行' : simulationVisible ? '关闭面板' : '试运行' }}
      </el-button>
      <el-tooltip v-if="!readOnly" content="保存" placement="bottom">
        <el-button class="toolbar-save" aria-label="保存" :disabled="editingDisabled" @click="$emit('save')">
          <svg-icon icon-class="save" />
        </el-button>
      </el-tooltip>
    </div>

    <div class="toolbar-group">
      <el-tooltip content="缩小" placement="bottom">
        <el-button icon="ZoomOut" aria-label="缩小" @click="$emit('zoom', false)" />
      </el-tooltip>
      <el-tooltip content="显示全部节点" placement="bottom">
        <el-button icon="Rank" aria-label="自适应画布" @click="$emit('zoom', 'fit')" />
      </el-tooltip>
      <el-tooltip content="放大" placement="bottom">
        <el-button icon="ZoomIn" aria-label="放大" @click="$emit('zoom', true)" />
      </el-tooltip>
    </div>

    <div class="toolbar-group">
      <el-tooltip :content="`撤销（${modKey} + Z）`" placement="bottom">
        <el-button icon="RefreshLeft" aria-label="撤销上一步" :disabled="editingDisabled || !canUndo" @click="$emit('undo')" />
      </el-tooltip>
      <el-tooltip :content="`重做（${modKey} + Shift + Z）`" placement="bottom">
        <el-button icon="RefreshRight" aria-label="重做下一步" :disabled="editingDisabled || !canRedo" @click="$emit('redo')" />
      </el-tooltip>
    </div>

    <div class="toolbar-group">
      <el-tooltip :content="selectionMode ? '退出框选' : '拖拽拉框选择多个节点'" placement="bottom">
        <el-button icon="Crop" aria-label="框选" :aria-pressed="selectionMode" :class="{ 'is-active': selectionMode }"
                   :disabled="editingDisabled" @click="$emit('selection')" />
      </el-tooltip>
      <el-tooltip :content="minimapVisible ? '关闭小地图' : '小地图：整体导航'" placement="bottom">
        <el-button icon="MapLocation" aria-label="小地图" :aria-pressed="minimapVisible" :class="{ 'is-active': minimapVisible }"
                   @click="$emit('minimap')" />
      </el-tooltip>
      <el-tooltip v-if="classics && !readOnly" content="一键整理：按分层重新排版，可撤销" placement="bottom">
        <el-button icon="MagicStick" aria-label="一键整理" :disabled="editingDisabled" @click="$emit('layout')" />
      </el-tooltip>
    </div>

    <div class="toolbar-group" v-if="!embedded && !readOnly && !simulationActive">
      <el-tooltip content="流程配置" placement="bottom">
        <el-button icon="Setting" aria-label="流程配置" @click="$emit('configure')" />
      </el-tooltip>
    </div>

    <div class="toolbar-group">
      <el-dropdown trigger="click" placement="bottom-end" @command="handleCommand">
        <el-button icon="MoreFilled" aria-label="更多画布操作" />
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item icon="Picture" command="download-image" :disabled="simulationActive">下载流程图</el-dropdown-item>
            <el-dropdown-item icon="Download" command="download-json" :disabled="simulationActive">下载 JSON</el-dropdown-item>
            <el-dropdown-item v-if="!readOnly" class="toolbar-danger" icon="Delete" command="clear" divided
                              :disabled="editingDisabled">清空画布</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
      <el-popover placement="bottom-end" :width="360" trigger="click">
        <template #reference>
          <el-button icon="QuestionFilled" aria-label="操作帮助" />
        </template>
        <div class="toolbar-help">
          <div class="toolbar-help-title">快捷键</div>
          <ul>
            <li><span>保存流程</span><kbd>{{ modKey }} + S</kbd></li>
            <li><span>撤销 / 重做</span><kbd>{{ modKey }} + Z / ⇧ + {{ modKey }} + Z</kbd></li>
            <li><span>删除选中元素</span><kbd>Delete / Backspace</kbd></li>
          </ul>
          <div class="toolbar-help-title">鼠标操作</div>
          <ul>
            <li><span>编辑节点 / 连线属性</span><kbd>单击节点或连线</kbd></li>
            <li><span>复制、删除、设置退回线</span><kbd>右键节点或连线</kbd></li>
            <li><span>流程配置</span><kbd>单击画布空白</kbd></li>
            <li><span>平移 / 缩放画布</span><kbd>空白拖拽 / 滚轮</kbd></li>
          </ul>
          <div class="toolbar-help-title">画布辅助</div>
          <ul>
            <li><span>框选多个节点</span><kbd>开启框选后拖拽</kbd></li>
            <li><span>查看全图</span><kbd>自适应 / 小地图</kbd></li>
            <li><span>导出、清空画布</span><kbd>更多画布操作</kbd></li>
            <li><span>在画布上自动流转</span><kbd>试运行 → 开始流转</kbd></li>
          </ul>
        </div>
      </el-popover>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  canUndo: Boolean,
  canRedo: Boolean,
  readOnly: Boolean,
  simulationActive: Boolean,
  simulationLoading: Boolean,
  simulationVisible: Boolean,
  selectionMode: Boolean,
  minimapVisible: Boolean,
  classics: Boolean,
  embedded: Boolean
})

const emit = defineEmits([
  'zoom', 'undo', 'redo', 'selection', 'minimap', 'layout', 'configure',
  'simulate', 'save', 'download-image', 'download-json', 'clear'
])

const editingDisabled = computed(() => props.readOnly || props.simulationActive)
const modKey = computed(() => /mac/i.test(navigator.userAgent || '') ? '⌘' : 'Ctrl')

function handleCommand(command) {
  emit(command)
}
</script>

<style scoped>
.design-toolbar {
  position: absolute;
  top: 12px;
  right: calc(var(--wf-canvas-inset, 0px) + 16px);
  z-index: 10;
  display: flex;
  align-items: center;
  max-width: calc(100% - var(--wf-canvas-inset, 0px) - 100px);
  padding: 4px;
  overflow-x: auto;
  scrollbar-width: none;
  background: var(--wf-bg-white, #fff);
  border: 1px solid var(--wf-border-lighter, #ebeef5);
  border-radius: 10px;
  box-shadow: 0 4px 16px rgba(29, 33, 41, 0.08);
  transition: right var(--wf-panel-ease, 0.24s ease);
}

.design-toolbar::-webkit-scrollbar {
  display: none;
}

.toolbar-group {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 2px;
  padding: 0 4px;
  border-right: 1px solid var(--wf-border-lighter, #ebeef5);
}

.toolbar-group:last-child {
  border-right: none;
}

.toolbar-group .el-button {
  width: 32px;
  height: 32px;
  padding: 0;
  margin: 0;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--wf-text-regular, #606266);
  font-size: 16px;
}

.toolbar-group .el-button:hover:not(:disabled),
.toolbar-group .el-button.is-active {
  color: var(--wf-primary, #409eff);
  background: var(--wf-primary-light, #ecf5ff);
}

.toolbar-group .el-button:focus-visible {
  outline: 2px solid var(--wf-primary, #409eff);
  outline-offset: -2px;
}

.toolbar-group .el-button:disabled {
  color: var(--wf-text-placeholder, #c0c4cc);
  opacity: 0.6;
}

.toolbar-group .toolbar-simulation {
  width: auto;
  padding: 0 10px;
  font-size: 13px;
  white-space: nowrap;
}

.toolbar-group .toolbar-save {
  color: var(--wf-primary, #409eff);
}

.toolbar-danger:not(.is-disabled) {
  color: var(--wf-danger, #f56c6c);
}

.toolbar-help {
  font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "Helvetica Neue", "Microsoft YaHei", sans-serif;
  -webkit-font-smoothing: antialiased;
}

.toolbar-help-title {
  margin: 2px 0 8px;
  color: var(--wf-text-secondary, #909399);
  font-size: 12px;
  font-weight: 600;
}

.toolbar-help-title:not(:first-child) {
  margin-top: 14px;
}

.toolbar-help ul {
  margin: 0;
  padding: 0;
  list-style: none;
}

.toolbar-help li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 4px 0;
  color: var(--wf-text-primary, #303133);
  font-size: 13px;
}

.toolbar-help kbd {
  padding: 2px 6px;
  border: 1px solid var(--wf-border-light, #dcdfe6);
  border-radius: var(--wf-radius-sm, 4px);
  background: var(--wf-bg-page, #f5f7fa);
  color: var(--wf-text-regular, #606266);
  font-family: inherit;
  font-size: 12px;
  text-align: right;
}

html.dark .design-toolbar {
  border-color: var(--wf-border-color, #333);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.35);
}

@media (max-width: 1024px) {
  .design-toolbar {
    top: 8px;
    right: 8px;
    max-width: calc(100% - 92px);
  }
}

@media (max-width: 480px) {
  .toolbar-group {
    padding: 0 2px;
  }
}
</style>
