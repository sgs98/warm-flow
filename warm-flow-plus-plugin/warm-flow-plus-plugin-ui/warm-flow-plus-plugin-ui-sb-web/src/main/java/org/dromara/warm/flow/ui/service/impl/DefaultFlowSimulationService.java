/*
 *    Copyright 2026, may (1742057357@qq.com).
 *
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 *    Unless required by applicable law or agreed to in writing, software
 *    distributed under the License is distributed on an "AS IS" BASIS,
 *    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *    See the License for the specific language governing permissions and
 *    limitations under the License.
 */
package org.dromara.warm.flow.ui.service.impl;

import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.dto.DefJson;
import org.dromara.warm.flow.core.dto.NodeJson;
import org.dromara.warm.flow.core.dto.SkipJson;
import org.dromara.warm.flow.core.entity.Definition;
import org.dromara.warm.flow.core.entity.HisTask;
import org.dromara.warm.flow.core.enums.ActivityStatus;
import org.dromara.warm.flow.core.enums.PublishStatus;
import org.dromara.warm.flow.core.enums.SkipType;
import org.dromara.warm.flow.core.utils.ExpressionUtil;
import org.dromara.warm.flow.core.utils.ListenerUtil;
import org.dromara.warm.flow.core.workflow.command.CompleteCommand;
import org.dromara.warm.flow.core.workflow.command.StartCommand;
import org.dromara.warm.flow.core.workflow.context.OperatorContext;
import org.dromara.warm.flow.core.workflow.result.WorkflowResult;
import org.dromara.warm.flow.core.workflow.result.WorkflowTaskView;
import org.dromara.warm.flow.ui.dto.SimulationRequest;
import org.dromara.warm.flow.ui.dto.SimulationResult;
import org.dromara.warm.flow.ui.dto.SimulationRoute;
import org.dromara.warm.flow.ui.dto.SimulationTrace;
import org.dromara.warm.flow.ui.service.FlowSimulationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 使用真实引擎执行设计器草稿，所有写入都在回滚事务中完成。
 *
 * @author may
 */
public class DefaultFlowSimulationService implements FlowSimulationService {

    private static final Logger log = LoggerFactory.getLogger(DefaultFlowSimulationService.class);

    private static final int MAX_NODES = 32;
    private static final int MAX_ACTIONS = 32;
    private static final int MAX_VARIABLE_BYTES = 65536;

    private final TransactionTemplate transactionTemplate;

    public DefaultFlowSimulationService(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public SimulationResult simulate(SimulationRequest request) {
        if (transactionTemplate == null) {
            return failure("TRANSACTION_MANAGER_MISSING", "未配置事务管理器，无法安全执行试运行");
        }
        try {
            validateRequest(request);
        } catch (IllegalArgumentException exception) {
            return failure("UNSUPPORTED_DRAFT", exception.getMessage());
        }
        try {
            SimulationResult result;
            try (ListenerUtil.ListenerSuppression ignored = ListenerUtil.suppressListeners()) {
                result = transactionTemplate.execute(status -> {
                    try {
                        return execute(request);
                    } catch (Exception exception) {
                        log.warn("设计器试运行失败", exception);
                        return failure("EXECUTION_FAILED", messageOf(exception));
                    } finally {
                        status.setRollbackOnly();
                    }
                });
            }
            return result == null ? failure("EXECUTION_FAILED", "试运行事务未返回结果") : result;
        } catch (RuntimeException exception) {
            log.warn("设计器试运行事务异常", exception);
            return failure("EXECUTION_FAILED", messageOf(exception));
        }
    }

    private SimulationResult execute(SimulationRequest request) throws Exception {
        DefJson draft = request.getDraft();
        String flowCode = "sim_" + UUID.randomUUID().toString().replace("-", "");
        draft.setId(null);
        draft.setIsPublish(PublishStatus.UNPUBLISHED.getKey());
        draft.setFlowCode(flowCode);
        draft.setFlowName("试运行 - " + draft.getFlowName());
        FlowEngine.defService().saveDef(draft, false);

        Definition definition = FlowEngine.defService().queryByCodeList(List.of(flowCode)).get(0);
        definition.setActivityStatus(ActivityStatus.ACTIVITY.getKey());
        FlowEngine.defService().updateById(definition);
        FlowEngine.defService().updatePublishStatus(List.of(definition.getId()), PublishStatus.PUBLISHED.getKey());

        OperatorContext operator = new OperatorContext("admin");
        operator.setIgnorePermission(true);
        StartCommand start = new StartCommand();
        start.setFlowCode(flowCode);
        start.setBusinessId("simulation-business");
        start.setOperator(operator);
        start.setVariables(request.getVariables());
        WorkflowResult current = FlowEngine.workflow().start(start);

        List<String> visited = new ArrayList<>();
        for (String nodeCode : request.getActions()) {
            WorkflowTaskView task = current.getCurrentTasks().stream()
                .filter(candidate -> nodeCode.equals(candidate.getNodeCode()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("当前没有节点待办: " + nodeCode));
            CompleteCommand complete = new CompleteCommand();
            complete.setTaskId(task.getTaskId());
            String handler = task.getHandlers() == null ? null : task.getHandlers().stream()
                .filter(this::notEmpty).sorted().findFirst().orElse(null);
            NodeJson node = draft.getNodeList().stream()
                .filter(candidate -> nodeCode.equals(candidate.getNodeCode())).findFirst().orElseThrow();
            if (handler == null && !notEmpty(node.getPermissionFlag())) {
                handler = operator.getHandler();
            }
            if (handler == null) {
                throw new IllegalStateException("当前节点没有可模拟办理人: " + nodeCode);
            }
            OperatorContext approver = new OperatorContext(handler);
            approver.setIgnorePermission(true);
            complete.setOperator(approver);
            current = FlowEngine.workflow().complete(complete);
            visited.add(nodeCode);
        }

        SimulationResult result = new SimulationResult();
        result.setSuccess(true);
        result.setFlowStatus(current.getFlowStatus());
        result.setVisitedTasks(visited);
        result.setPendingNodes(current.getCurrentTasks().stream().map(WorkflowTaskView::getNodeCode).sorted().toList());
        List<SimulationTrace> trace = trace(current.getInstanceId());
        result.setTrace(trace);
        result.setRoute(route(draft, trace, request.getVariables(), result.getPendingNodes()));
        result.setLimitations(List.of(
            "草稿在回滚事务中运行，不会保存流程实例与历史任务",
            "试运行期间不触发流程监听器",
            "按当前待办办理人模拟通过，不校验宿主登录权限"));
        return result;
    }

    private List<SimulationTrace> trace(Long instanceId) {
        List<HisTask> histories = FlowEngine.hisTaskService().getByInsId(instanceId);
        List<SimulationTrace> trace = new ArrayList<>();
        for (HisTask history : histories) {
            SimulationTrace item = new SimulationTrace();
            item.setNodeCode(history.getNodeCode());
            item.setTargetNodeCode(history.getTargetNodeCode());
            item.setSkipType(history.getSkipType());
            item.setFlowStatus(history.getFlowStatus());
            trace.add(item);
        }
        return trace;
    }

    private List<SimulationRoute> route(DefJson draft, List<SimulationTrace> trace,
                                        Map<String, Object> variables, List<String> pendingNodes) {
        Map<String, NodeJson> nodes = new LinkedHashMap<>();
        for (NodeJson node : draft.getNodeList()) {
            nodes.put(node.getNodeCode(), node);
        }
        Set<String> visitedEdges = new HashSet<>();
        Set<String> pending = new HashSet<>(pendingNodes);
        List<SimulationRoute> route = new ArrayList<>();
        for (SimulationTrace item : trace) {
            NodeJson source = nodes.get(item.getNodeCode());
            if (source != null && Integer.valueOf(1).equals(source.getNodeType())
                && !pending.contains(source.getNodeCode()) && source.getSkipList() != null) {
                for (SkipJson skip : source.getSkipList()) {
                    NodeJson target = nodes.get(skip.getNextNodeCode());
                    if (target != null && Set.of(3, 4, 5).contains(target.getNodeType())) {
                        addRouteEdge(route, visitedEdges, skip);
                    }
                }
            }
            if (notEmpty(item.getNodeCode()) && notEmpty(item.getTargetNodeCode())) {
                for (String target : item.getTargetNodeCode().split(",")) {
                    List<SkipJson> path = findPath(item.getNodeCode(), target.trim(),
                        nodes, variables, new HashSet<>());
                    if (path == null) {
                        continue;
                    }
                    for (SkipJson skip : path) {
                        addRouteEdge(route, visitedEdges, skip);
                    }
                }
            }
        }
        return route;
    }

    private void addRouteEdge(List<SimulationRoute> route, Set<String> visitedEdges, SkipJson skip) {
        if (!visitedEdges.add(skip.getNowNodeCode() + "\u0000" + skip.getNextNodeCode())) {
            return;
        }
        SimulationRoute edge = new SimulationRoute();
        edge.setNodeCode(skip.getNowNodeCode());
        edge.setTargetNodeCode(skip.getNextNodeCode());
        route.add(edge);
    }

    private List<SkipJson> findPath(String source, String target, Map<String, NodeJson> nodes,
                                    Map<String, Object> variables, Set<String> active) {
        if (source.equals(target)) {
            return new ArrayList<>();
        }
        if (!active.add(source)) {
            return null;
        }
        NodeJson node = nodes.get(source);
        if (node == null) {
            return null;
        }
        List<SkipJson> candidates = selectSkips(node, variables);
        for (SkipJson skip : candidates) {
            if (target.equals(skip.getNextNodeCode())) {
                List<SkipJson> path = new ArrayList<>();
                path.add(skip);
                return path;
            }
        }
        for (SkipJson skip : candidates) {
            List<SkipJson> rest = findPath(skip.getNextNodeCode(), target, nodes, variables,
                new HashSet<>(active));
            if (rest != null) {
                rest.add(0, skip);
                return rest;
            }
        }
        return null;
    }

    private List<SkipJson> selectSkips(NodeJson node, Map<String, Object> variables) {
        List<SkipJson> skips = node.getSkipList();
        if (skips == null || skips.isEmpty()) {
            return List.of();
        }
        if (Integer.valueOf(5).equals(node.getNodeType())) {
            return skips.stream().filter(skip -> !notEmpty(skip.getSkipCondition())
                || ExpressionUtil.evalCondition(skip.getSkipCondition(), variables)).toList();
        }
        if (node.getNodeType() == null || node.getNodeType() != 3) {
            return skips;
        }
        SkipJson defaultSkip = null;
        for (SkipJson skip : skips) {
            if (!notEmpty(skip.getSkipCondition())) {
                if (defaultSkip == null) {
                    defaultSkip = skip;
                }
            } else if (ExpressionUtil.evalCondition(skip.getSkipCondition(), variables)) {
                return List.of(skip);
            }
        }
        return defaultSkip == null ? List.of() : List.of(defaultSkip);
    }

    private void validateRequest(SimulationRequest request) {
        if (request == null || request.getDraft() == null) {
            throw new IllegalArgumentException("缺少流程草稿");
        }
        DefJson draft = request.getDraft();
        if (draft.getNodeList() == null || draft.getNodeList().isEmpty()
            || draft.getNodeList().size() > MAX_NODES) {
            throw new IllegalArgumentException("节点数量必须在 1 到 32 之间");
        }
        if (request.getVariables() == null) {
            request.setVariables(Map.of());
        }
        String variableJson = FlowEngine.jsonConvert.objToStr(request.getVariables());
        if (variableJson != null
            && variableJson.getBytes(StandardCharsets.UTF_8).length > MAX_VARIABLE_BYTES) {
            throw new IllegalArgumentException("流程变量超过 64 KiB");
        }
        if (request.getActions() == null) {
            request.setActions(List.of());
        }
        if (request.getActions().size() > MAX_ACTIONS
            || request.getActions().stream().anyMatch(code -> code == null
            || !code.matches("[A-Za-z0-9_-]{1,64}"))) {
            throw new IllegalArgumentException("办理动作不合法或超过 32 个");
        }
        if (notEmpty(draft.getListenerPath()) || notEmpty(draft.getListenerType())) {
            throw new IllegalArgumentException("试运行不执行流程监听器");
        }
        if (notEmpty(draft.getFormPath()) || "Y".equals(draft.getFormCustom())) {
            throw new IllegalArgumentException("试运行不支持业务表单");
        }
        if (notEmpty(draft.getDefConfig()) && !"{}".equals(draft.getDefConfig())) {
            if (!"{\"autoPass\":false}".equals(draft.getDefConfig().replace(" ", ""))) {
                throw new IllegalArgumentException("试运行不支持定义级扩展配置");
            }
        }

        Map<String, List<String>> graph = new LinkedHashMap<>();
        int edges = 0;
        int starts = 0;
        int ends = 0;
        for (NodeJson node : draft.getNodeList()) {
            if (node == null || node.getNodeType() == null || !Set.of(0, 1, 2, 3, 4, 5).contains(node.getNodeType())) {
                throw new IllegalArgumentException("试运行仅支持开始、结束、审批和排他、并行、包容网关");
            }
            String nodeCode = node.getNodeCode();
            if (nodeCode == null || !nodeCode.matches("[A-Za-z0-9_-]{1,64}") || graph.containsKey(nodeCode)) {
                throw new IllegalArgumentException("节点编码不合法或重复: " + nodeCode);
            }
            if (notEmpty(node.getListenerPath()) || notEmpty(node.getListenerType())) {
                throw new IllegalArgumentException("试运行不执行节点监听器: " + nodeCode);
            }
            if (notEmpty(node.getNodeConfig()) || notEmpty(node.getEventType()) || notEmpty(node.getEventName())
                || notEmpty(node.getAttachedToNodeCode()) || node.getInterrupting() != null) {
                throw new IllegalArgumentException("试运行不支持节点配置或事件: " + nodeCode);
            }
            if ((notEmpty(node.getCooperateType()) && !"parallel".equals(node.getCooperateType()))
                || (notEmpty(node.getNodeRatio()) && !node.getNodeRatio().matches("0|[1-9][0-9]?|100"))
                || notEmpty(node.getAnyNodeSkip())) {
                throw new IllegalArgumentException("试运行仅支持或签、比例票签和全员会签，不支持任意跳转: " + nodeCode);
            }
            if (notEmpty(node.getExt()) && !"[]".equals(node.getExt())) {
                try {
                    List<Map<String, Object>> extensions = FlowEngine.jsonConvert.strToList(node.getExt());
                    if (extensions == null || extensions.stream().anyMatch(extension -> extension == null
                        || !"ButtonPermissionEnum".equals(extension.get("code")))) {
                        throw new IllegalArgumentException("试运行不支持执行型节点扩展属性: " + nodeCode);
                    }
                } catch (RuntimeException exception) {
                    throw new IllegalArgumentException("试运行仅支持按钮权限扩展属性: " + nodeCode, exception);
                }
            }
            if (node.getExtMap() != null && node.getExtMap().keySet().stream()
                .anyMatch(key -> !"ButtonPermissionEnum".equals(key))) {
                throw new IllegalArgumentException("试运行不支持节点扩展属性: " + nodeCode);
            }
            if (notEmpty(node.getFormPath()) || "Y".equals(node.getFormCustom())) {
                throw new IllegalArgumentException("试运行不支持业务表单: " + nodeCode);
            }
            String permission = node.getPermissionFlag();
            if (node.getNodeType() == 1 && notEmpty(permission)
                && !permission.matches("(simulation-user|user:[A-Za-z0-9_-]{1,64})(@@user:[A-Za-z0-9_-]{1,64})*")) {
                throw new IllegalArgumentException("试运行仅支持演示用户办理人: " + nodeCode);
            }
            if (node.getNodeType() != 1 && notEmpty(permission)) {
                throw new IllegalArgumentException("非审批节点不能配置办理人: " + nodeCode);
            }
            starts += node.getNodeType() == 0 ? 1 : 0;
            ends += node.getNodeType() == 2 ? 1 : 0;
            List<String> targets = new ArrayList<>();
            List<SkipJson> skips = node.getSkipList() == null ? List.of() : node.getSkipList();
            for (SkipJson edge : skips) {
                if (edge == null || !nodeCode.equals(edge.getNowNodeCode())) {
                    throw new IllegalArgumentException("连线来源不合法: " + nodeCode);
                }
                if (!SkipType.PASS.getKey().equals(edge.getSkipType())) {
                    throw new IllegalArgumentException("试运行仅支持通过连线: " + nodeCode);
                }
                String condition = edge.getSkipCondition();
                if (notEmpty(condition)
                    && !condition.matches("(eq|ne|gt|ge|lt|le)@@[A-Za-z][A-Za-z0-9_]*\\|[A-Za-z0-9_.-]+")) {
                    throw new IllegalArgumentException("试运行仅支持内置变量比较条件: " + nodeCode);
                }
                if (edge.getNextNodeCode() == null || !edge.getNextNodeCode().matches("[A-Za-z0-9_-]{1,64}")) {
                    throw new IllegalArgumentException("连线目标编码不合法: " + nodeCode);
                }
                targets.add(edge.getNextNodeCode());
                edges++;
            }
            if (node.getNodeType() == 0 && targets.size() != 1) {
                throw new IllegalArgumentException("开始节点必须且只能有一条出口");
            }
            if (node.getNodeType() == 2 && !targets.isEmpty()) {
                throw new IllegalArgumentException("结束节点不能有出口");
            }
            if (node.getNodeType() == 1 && targets.size() != 1) {
                throw new IllegalArgumentException("普通审批节点必须且只能有一条出口: " + nodeCode);
            }
            if (node.getNodeType() >= 3 && targets.isEmpty()) {
                throw new IllegalArgumentException("网关必须有出口: " + nodeCode);
            }
            graph.put(nodeCode, targets);
        }
        if (starts != 1 || ends != 1) {
            throw new IllegalArgumentException("草稿必须包含唯一开始和结束节点");
        }
        if (edges > 64) {
            throw new IllegalArgumentException("最多支持 64 条连线");
        }
        Set<String> completed = new HashSet<>();
        for (String code : graph.keySet()) {
            visit(code, graph, new HashSet<>(), completed);
        }
        String startCode = draft.getNodeList().stream().filter(node -> node.getNodeType() == 0)
            .map(NodeJson::getNodeCode).findFirst().orElseThrow();
        String endCode = draft.getNodeList().stream().filter(node -> node.getNodeType() == 2)
            .map(NodeJson::getNodeCode).findFirst().orElseThrow();
        Set<String> reachable = new HashSet<>();
        collectReachable(startCode, graph, reachable);
        if (reachable.size() != graph.size()) {
            throw new IllegalArgumentException("草稿包含从开始节点不可达的节点");
        }
        Map<String, List<String>> reverse = new LinkedHashMap<>();
        graph.forEach((source, targets) -> targets.forEach(target ->
            reverse.computeIfAbsent(target, key -> new ArrayList<>()).add(source)));
        Set<String> reachesEnd = new HashSet<>();
        collectReachable(endCode, reverse, reachesEnd);
        if (reachesEnd.size() != graph.size()) {
            throw new IllegalArgumentException("草稿包含无法到达结束节点的节点");
        }
    }

    private void visit(String code, Map<String, List<String>> graph,
                       Set<String> active, Set<String> completed) {
        if (!graph.containsKey(code)) {
            throw new IllegalArgumentException("连线目标不存在: " + code);
        }
        if (completed.contains(code)) {
            return;
        }
        if (!active.add(code)) {
            throw new IllegalArgumentException("试运行不支持循环流程");
        }
        for (String target : graph.get(code)) {
            visit(target, graph, active, completed);
        }
        active.remove(code);
        completed.add(code);
    }

    private void collectReachable(String code, Map<String, List<String>> graph, Set<String> reachable) {
        if (!reachable.add(code)) {
            return;
        }
        for (String target : graph.getOrDefault(code, List.of())) {
            collectReachable(target, graph, reachable);
        }
    }

    private boolean notEmpty(String value) {
        return value != null && !value.isBlank();
    }

    private SimulationResult failure(String code, String message) {
        SimulationResult result = new SimulationResult();
        result.setSuccess(false);
        result.setCode(code);
        result.setMessage(message);
        return result;
    }

    private String messageOf(Exception exception) {
        return exception.getMessage() == null ? exception.toString() : exception.getMessage();
    }
}
