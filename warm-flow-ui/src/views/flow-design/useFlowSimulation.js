import { nextTick, onUnmounted, ref } from 'vue'
import { simulateJson } from '@/api/flow/definition'
import { logicFlowJsonToWarmFlow } from '@/components/design/common/js/tool'
import './simulation.css'

export function useFlowSimulation({ lf, logicJson, definitionId, containerRef, suppressDirty }) {
  const visible = ref(false)
  const variablesText = ref('{}')
  const loading = ref(false)
  const error = ref('')
  const result = ref(null)
  const actions = ref([])
  const sessionActive = ref(false)
  const autoRunning = ref(false)
  const previousSilentMode = ref(null)

  let canvasObserver = null
  let runToken = 0
  let overlayKey = ''
  let animatedEdgeRoute = ''

  function preventContextMenu(event) {
    if (!sessionActive.value) return
    event.preventDefault()
    event.stopImmediatePropagation()
  }

  function open() {
    if (visible.value) {
      close()
      return
    }
    visible.value = true
    reset()
  }

  function reset() {
    runToken++
    actions.value = []
    result.value = null
    error.value = ''
    autoRunning.value = false
    const wasActive = previousSilentMode.value !== null
    sessionActive.value = false
    canvasObserver?.disconnect()
    canvasObserver = null
    containerRef.value?.removeEventListener('contextmenu', preventContextMenu, true)
    if (wasActive && lf.value?.updateEditConfig) {
      suppressDirty()
      lf.value.updateEditConfig({ isSilentMode: previousSilentMode.value })
    }
    previousSilentMode.value = null
    clearCanvas()
  }

  function close() {
    if (loading.value) return
    reset()
    visible.value = false
  }

  function parseVariables() {
    const text = variablesText.value?.trim()
    if (!text) return {}
    let variables
    try {
      variables = JSON.parse(text)
    } catch (e) {
      throw new Error('流程变量不是合法 JSON')
    }
    if (!variables || Array.isArray(variables) || typeof variables !== 'object') {
      throw new Error('流程变量必须是 JSON 对象')
    }
    return variables
  }

  async function run() {
    if (!lf.value?.getGraphData) {
      error.value = '画布尚未初始化'
      sessionActive.value = false
      restoreEditMode()
      return false
    }
    let variables
    try {
      variables = parseVariables()
    } catch (e) {
      error.value = e.message
      if (!result.value?.success) {
        sessionActive.value = false
        restoreEditMode()
      }
      return false
    }
    let draft
    try {
      const graphData = lf.value.getGraphData()
      draft = JSON.parse(logicFlowJsonToWarmFlow({
        ...logicJson.value,
        id: definitionId.value,
        nodes: graphData.nodes,
        edges: graphData.edges
      }))
    } catch (e) {
      error.value = e?.message || '流程草稿读取失败'
      if (!result.value?.success) {
        sessionActive.value = false
        restoreEditMode()
      }
      return false
    }

    loading.value = true
    error.value = ''
    try {
      const response = await simulateJson({
        draft,
        variables,
        actions: actions.value
      })
      const nextResult = response?.data ?? response
      if (!nextResult?.success) {
        error.value = nextResult?.message || '试运行失败'
        if (!result.value?.success) {
          sessionActive.value = false
          restoreEditMode()
        }
        return false
      }
      result.value = nextResult
      await nextTick()
      syncCanvas()
      return true
    } catch (e) {
      error.value = e?.message || '试运行失败'
      if (!result.value?.success) {
        sessionActive.value = false
        restoreEditMode()
      }
      return false
    } finally {
      loading.value = false
    }
  }

  async function start() {
    runToken++
    const currentToken = runToken
    actions.value = []
    result.value = null
    error.value = ''
    sessionActive.value = true
    previousSilentMode.value = lf.value?.graphModel?.editConfigModel?.isSilentMode ?? false
    suppressDirty()
    lf.value?.updateEditConfig?.({ isSilentMode: true })
    containerRef.value?.addEventListener('contextmenu', preventContextMenu, true)
    canvasObserver?.disconnect()
    canvasObserver = new MutationObserver(() => syncCanvas())
    const base = containerRef.value?.querySelector('.lf-base')
    if (base) {
      canvasObserver.observe(base, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['class']
      })
    }
    const success = await run()
    if (success) {
      autoRun(currentToken)
    }
  }

  function restoreEditMode() {
    if (previousSilentMode.value === null) return
    suppressDirty()
    lf.value?.updateEditConfig?.({ isSilentMode: previousSilentMode.value })
    previousSilentMode.value = null
    containerRef.value?.removeEventListener('contextmenu', preventContextMenu, true)
    canvasObserver?.disconnect()
    canvasObserver = null
  }

  async function complete(nodeCode) {
    if (!nodeCode || loading.value || !sessionActive.value || autoRunning.value) return
    actions.value = [...actions.value, nodeCode]
    const success = await run()
    if (!success) {
      actions.value = actions.value.slice(0, -1)
    }
  }

  function handleNodeClick(nodeCode) {
    if (!sessionActive.value) return false
    if (result.value?.pendingNodes?.includes(nodeCode)) {
      complete(nodeCode)
    }
    return true
  }

  function wait(delay) {
    return new Promise(resolve => setTimeout(resolve, delay))
  }

  async function autoRun(currentToken) {
    if (currentToken !== runToken) return
    autoRunning.value = true
    try {
      while (currentToken === runToken && visible.value && sessionActive.value) {
        const pendingNode = result.value?.pendingNodes?.[0]
        if (!pendingNode) break
        await wait(900)
        if (currentToken !== runToken) break
        actions.value = [...actions.value, pendingNode]
        const success = await run()
        if (!success) {
          actions.value = actions.value.slice(0, -1)
          break
        }
      }
    } finally {
      if (currentToken === runToken) {
        autoRunning.value = false
      }
    }
  }

  function syncCanvas() {
    const lfInstance = lf.value
    const base = containerRef.value?.querySelector('.lf-base')
    const currentResult = result.value
    if (!lfInstance || !base || !currentResult?.success) return

    const visitedNodes = new Set()
    const traversedEdges = new Set()
    let latestEdge = ''
    const routeSteps = currentResult.route?.length ? currentResult.route : (currentResult.trace || [])
    routeSteps.forEach(step => {
      if (step.nodeCode) visitedNodes.add(step.nodeCode)
      if (step.targetNodeCode) {
        visitedNodes.add(step.targetNodeCode)
        const route = `${step.nodeCode}\u0000${step.targetNodeCode}`
        traversedEdges.add(route)
        latestEdge = route
      }
    })
    const pendingNodes = new Set(currentResult.pendingNodes || [])
    const latestHighlight = pendingNodes.size > 0 ? latestEdge : ''
    const models = lfInstance.graphModel.sortElements || []
    const rendered = Array.from(base.children)
      .filter(element => !element.classList.contains('wf-simulation-overlay'))
    const nodeModels = []
    const edgeElements = new Map()

    models.forEach((model, index) => {
      const root = rendered[index]
      if (!root) return
      if (model.sourceNodeId !== undefined) {
        const edge = root.matches('.lf-edge') ? root : root.querySelector('.lf-edge')
        if (!edge) return
        const route = `${model.sourceNodeId}\u0000${model.targetNodeId}`
        edgeElements.set(route, edge)
        toggleClass(edge, 'wf-simulation-edge-passed', traversedEdges.has(route))
        toggleClass(edge, 'wf-simulation-edge-latest', route === latestHighlight)
        return
      }
      const node = root.matches('.lf-node') ? root : root.querySelector('.lf-node')
      if (!node) return
      toggleClass(node, 'wf-simulation-node-passed', visitedNodes.has(model.id))
      toggleClass(node, 'wf-simulation-node-current', pendingNodes.has(model.id))
      if (visitedNodes.has(model.id) || pendingNodes.has(model.id)) {
        nodeModels.push({ model, current: pendingNodes.has(model.id) })
      }
    })

    renderOverlay(base, nodeModels)
    const latestEdgeElement = edgeElements.get(latestHighlight)
    if (latestEdgeElement && latestHighlight !== animatedEdgeRoute) {
      animatedEdgeRoute = latestHighlight
      animateEdge(latestEdgeElement)
    }
  }

  function toggleClass(element, className, enabled) {
    if (element.classList.contains(className) !== enabled) {
      element.classList.toggle(className, enabled)
    }
  }

  function createSvgElement(name, attributes = {}) {
    const element = document.createElementNS('http://www.w3.org/2000/svg', name)
    Object.entries(attributes).forEach(([key, value]) => element.setAttribute(key, value))
    return element
  }

  function renderOverlay(base, nodeModels) {
    const key = nodeModels.map(item => `${item.model.id}:${item.current ? 1 : 0}`).join('|')
    let overlay = base.querySelector('.wf-simulation-overlay')
    if (!overlay) {
      overlay = createSvgElement('g', { class: 'wf-simulation-overlay', 'pointer-events': 'none' })
    }
    if (base.lastElementChild !== overlay) {
      base.appendChild(overlay)
    }
    if (key === overlayKey && overlay.childElementCount > 0) return
    overlayKey = key
    overlay.textContent = ''

    nodeModels.forEach(({ model, current }) => {
      const width = model.width || model.properties?.width || 100
      const height = model.height || model.properties?.height || 80
      const left = model.x - width / 2
      const top = model.y - height / 2
      const roundBridge = model.type === 'between' || model.type === 'service'

      if (current) {
        overlay.appendChild(roundBridge
          ? createSvgElement('rect', {
            class: 'wf-simulation-current-halo',
            x: left - 6, y: top - 6, width: width + 12, height: height + 12,
            rx: 16, ry: 16
          })
          : createSvgElement('circle', {
            class: 'wf-simulation-current-halo',
            cx: model.x, cy: model.y, r: Math.max(width, height) / 2 + 6
          }))
      }

      overlay.appendChild(roundBridge
        ? createSvgElement('rect', {
          class: current ? 'wf-simulation-ring-current' : 'wf-simulation-ring-passed',
          x: left - 4, y: top - 4, width: width + 8, height: height + 8,
          rx: 17, ry: 17
        })
        : createSvgElement('circle', {
          class: current ? 'wf-simulation-ring-current' : 'wf-simulation-ring-passed',
          cx: model.x, cy: model.y, r: Math.max(width, height) / 2 + 4
        }))

      if (!current) {
        const badge = createSvgElement('g', {
          transform: `translate(${left + width - 1} ${top + 1})`
        })
        const badgeScale = createSvgElement('g', { class: 'wf-simulation-check-badge' })
        badgeScale.appendChild(createSvgElement('circle', {
          cx: 0, cy: 0, r: 7,
          fill: 'var(--wf-success, #67c23a)',
          stroke: '#fff',
          'stroke-width': 1.6
        }))
        badgeScale.appendChild(createSvgElement('path', {
          d: 'M-3 0.2 L-0.8 2.5 L3.4 -2.2',
          fill: 'none',
          stroke: '#fff',
          'stroke-width': 1.6,
          'stroke-linecap': 'round',
          'stroke-linejoin': 'round'
        }))
        badge.appendChild(badgeScale)
        overlay.appendChild(badge)
      }
    })
  }

  function animateEdge(edgeElement) {
    const path = edgeElement.querySelector(':scope > g:first-child > path')
      || Array.from(edgeElement.querySelectorAll('path'))
        .find(element => element.getAttribute('marker-end'))
    if (!path || typeof path.getTotalLength !== 'function') return
    const length = path.getTotalLength()
    if (!length) return

    path.style.strokeDasharray = `${length}`
    path.style.strokeDashoffset = `${length}`
    const draw = path.animate(
      [{ strokeDashoffset: length }, { strokeDashoffset: 0 }],
      { duration: 560, easing: 'cubic-bezier(0.22, 1, 0.36, 1)', fill: 'forwards' }
    )
    draw.onfinish = () => {
      path.style.strokeDasharray = 'none'
      path.style.strokeDashoffset = '0'
    }

    const pathId = `wf-simulation-path-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`
    path.setAttribute('id', pathId)
    const runner = createSvgElement('circle', {
      class: 'wf-simulation-runner',
      r: 4.2,
      fill: 'var(--wf-primary, #409eff)',
      filter: 'drop-shadow(0 0 5px rgba(64, 158, 255, 0.9))'
    })
    const motion = createSvgElement('animateMotion', {
      dur: '0.62s',
      fill: 'freeze',
      calcMode: 'spline',
      keyTimes: '0;1',
      keySplines: '0.22 1 0.36 1'
    })
    const mpath = createSvgElement('mpath', { href: `#${pathId}` })
    mpath.setAttributeNS('http://www.w3.org/1999/xlink', 'xlink:href', `#${pathId}`)
    motion.appendChild(mpath)
    runner.appendChild(motion)
    edgeElement.appendChild(runner)
    setTimeout(() => runner.remove(), 720)
  }

  function clearCanvas() {
    overlayKey = ''
    animatedEdgeRoute = ''
    containerRef.value?.querySelector('.wf-simulation-overlay')?.remove()
    containerRef.value
      ?.querySelectorAll('.wf-simulation-node-passed, .wf-simulation-node-current, ' +
        '.wf-simulation-edge-passed, .wf-simulation-edge-latest, .wf-simulation-runner')
      .forEach(element => element.classList.remove(
        'wf-simulation-node-passed',
        'wf-simulation-node-current',
        'wf-simulation-edge-passed',
        'wf-simulation-edge-latest'
      ))
  }

  onUnmounted(() => {
    runToken++
    canvasObserver?.disconnect()
    canvasObserver = null
    containerRef.value?.removeEventListener('contextmenu', preventContextMenu, true)
  })

  return {
    visible,
    variablesText,
    loading,
    error,
    result,
    sessionActive,
    autoRunning,
    open,
    close,
    reset,
    start,
    handleNodeClick
  }
}
