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
package org.dromara.warm.flow.core.test.simulation;

import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.dto.DefJson;
import org.dromara.warm.flow.core.dto.NodeJson;
import org.dromara.warm.flow.core.dto.SkipJson;
import org.dromara.warm.flow.core.entity.Definition;
import org.dromara.warm.flow.core.enums.ActivityStatus;
import org.dromara.warm.flow.core.enums.PublishStatus;
import org.dromara.warm.flow.core.enums.SkipType;
import org.dromara.warm.flow.core.spi.GlobalListener;
import org.dromara.warm.flow.core.test.FlatJsonConvert;
import org.dromara.warm.flow.core.test.FlowTestHarness;
import org.dromara.warm.flow.core.workflow.command.CompleteCommand;
import org.dromara.warm.flow.core.workflow.command.StartCommand;
import org.dromara.warm.flow.core.workflow.context.OperatorContext;
import org.dromara.warm.flow.core.workflow.result.WorkflowResult;
import org.dromara.warm.flow.core.workflow.result.WorkflowTaskView;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 仅供技术验证的一次性子进程，严格限制输入，不作为可发布的模拟服务。
 *
 * @author may
 */
public final class SimulationWorkerPrototype {

    public static final String RESULT_PREFIX = "SIMULATION_RESULT=";

    private static final int MAX_REQUEST_BYTES = 65536;

    private static final String DESIGNER_ONLY_FIELDS = "modelValue,category,version,chartStatusColor,topText,"
        + "topTextShow,createBy,updateBy,categoryList,formPathList";

    private static final Set<String> SUPPORTED_PERMISSION_FLAGS = Set.of(
        "simulation-user", "user:approver1", "user:approver2", "user:approver3");

    private SimulationWorkerPrototype() {
    }

    public static void main(String[] args) throws Exception {
        FlatJsonConvert json = new FlatJsonConvert();
        Map<String, Object> request;
        DefJson draft;
        Map<String, Object> variables;
        List<?> actions;
        try {
            byte[] bytes = System.in.readNBytes(MAX_REQUEST_BYTES + 1);
            require(bytes.length <= MAX_REQUEST_BYTES, "请求超过 64 KiB");
            validateJsonDepth(bytes);
            request = json.strToMap(new String(bytes, StandardCharsets.UTF_8));
            require(request.keySet().equals(Set.of("draft", "variables", "actions")), "请求字段不受支持");
            Map<String, Object> draftInput = json.strToMap(json.objToStr(request.get("draft")));
            normalizeDesignerNumbers(draftInput);
            draft = json.strToBean(json.objToStr(draftInput), DefJson.class);
            validate(draft);
            require(request.get("variables") instanceof Map<?, ?>, "变量必须是对象");
            variables = json.strToMap(json.objToStr(request.get("variables")));
            require(request.get("actions") instanceof List<?>, "动作必须是数组");
            actions = (List<?>) request.get("actions");
            require(actions.size() <= 32 && actions.stream().allMatch(action -> action instanceof String nodeCode
                && nodeCode.matches("[A-Za-z0-9_-]{1,64}")), "动作不受支持");
        } catch (IllegalArgumentException exception) {
            writeResult(json, failure("UNSUPPORTED_DRAFT", exception));
            return;
        } catch (Exception exception) {
            writeResult(json, failure("UNSUPPORTED_DRAFT", exception));
            return;
        }

        Map<String, Object> response;
        try {
            response = execute(draft, variables, actions);
        } catch (Exception exception) {
            response = failure("EXECUTION_FAILED", exception);
        }
        writeResult(json, response);
    }

    private static void writeResult(FlatJsonConvert json, Map<String, Object> response) throws Exception {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
        writer.write(RESULT_PREFIX + json.objToStr(response));
        writer.newLine();
        writer.flush();
    }

    private static void validateJsonDepth(byte[] bytes) {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (byte value : bytes) {
            char character = (char) (value & 0xff);
            if (quoted) {
                if (escaped) {
                    escaped = false;
                } else if (character == '\\') {
                    escaped = true;
                } else if (character == '"') {
                    quoted = false;
                }
                continue;
            }
            if (character == '"') {
                quoted = true;
            } else if (character == '{' || character == '[') {
                depth++;
                require(depth <= 32, "JSON 嵌套超过 32 层");
            } else if (character == '}' || character == ']') {
                depth--;
                require(depth >= 0, "JSON 结构不合法");
            }
        }
        require(!quoted && depth == 0, "JSON 结构不完整");
    }

    private static void normalizeDesignerNumbers(Map<String, Object> draft) {
        require(draft.get("isPublish") == null || draft.get("isPublish") instanceof Number
            || (draft.get("isPublish") instanceof String text && text.matches("\\d+")), "isPublish 必须是数字");
        Object isPublish = draft.remove("isPublish");
        draft.put("isPublish", isPublish == null ? 0 : Integer.parseInt(isPublish.toString()));
        require(draft.get("id") == null || draft.get("id") instanceof Number
            || (draft.get("id") instanceof String text && text.matches("\\d+")), "id 必须是数字");
        Object id = draft.remove("id");
        require(id == null || id instanceof Number || (id instanceof String text && text.matches("\\d+")), "id 必须是数字");
        draft.put("id", id);
        for (Object item : (List<?>) draft.get("nodeList")) {
            Map<String, Object> node = (Map<String, Object>) item;
            Object nodeType = node.remove("nodeType");
            require(nodeType instanceof Number || (nodeType instanceof String text && text.matches("\\d+")),
                "nodeType 必须是数字");
            node.put("nodeType", Integer.parseInt(nodeType.toString()));
            Object status = node.remove("status");
            require(status == null || status instanceof Number
                || (status instanceof String text && text.matches("\\d+")), "节点状态必须是数字");
            node.put("status", status);
        }
    }

    private static Map<String, Object> execute(DefJson draft, Map<String, Object> variables, List<?> actions) throws Exception {
        try (FlowTestHarness harness = new FlowTestHarness()) {
            harness.register(GlobalListener.class, null);
            FlowEngine.initGlobalListener();
            draft.setId(null);
            FlowEngine.defService().saveDef(draft, false);
            Definition definition = FlowEngine.defService().queryByCodeList(List.of(draft.getFlowCode())).get(0);
            definition.setActivityStatus(ActivityStatus.ACTIVITY.getKey());
            FlowEngine.defService().updateById(definition);
            FlowEngine.defService().updatePublishStatus(List.of(definition.getId()), PublishStatus.PUBLISHED.getKey());

            OperatorContext operator = new OperatorContext(nodePermissionUser(draft));
            operator.setIgnorePermission(true);
            StartCommand start = new StartCommand();
            start.setFlowCode(draft.getFlowCode());
            start.setBusinessId("simulation-business");
            start.setOperator(operator);
            start.setVariables(variables);
            WorkflowResult current = FlowEngine.workflow().start(start);
            List<String> visited = new ArrayList<>();
            for (Object action : actions) {
                String nodeCode = (String) action;
                WorkflowTaskView task = current.getCurrentTasks().stream()
                    .filter(candidate -> nodeCode.equals(candidate.getNodeCode())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("当前没有节点待办: " + nodeCode));
                CompleteCommand complete = new CompleteCommand();
                complete.setTaskId(task.getTaskId());
                complete.setOperator(operator);
                current = FlowEngine.workflow().complete(complete);
                visited.add(nodeCode);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("flowStatus", current.getFlowStatus());
            result.put("visitedTasks", visited);
            result.put("trace", FlowEngine.hisTaskService().getByInsId(current.getInstanceId()).stream()
                .map(history -> {
                    Map<String, Object> step = new LinkedHashMap<>();
                    step.put("nodeCode", history.getNodeCode());
                    step.put("targetNodeCode", history.getTargetNodeCode());
                    step.put("skipType", history.getSkipType());
                    step.put("flowStatus", history.getFlowStatus());
                    return step;
                }).toList());
            result.put("pendingNodes", current.getCurrentTasks().stream().map(WorkflowTaskView::getNodeCode).toList());
            result.put("limitations", List.of("按草稿演示用户模拟办理；未验证宿主权限与外部集成", "失败后丢弃 Worker 会话"));
            return result;
        }
    }

    private static void validate(DefJson draft) {
        require(draft != null && draft.getFlowCode() != null
            && draft.getFlowCode().matches("[A-Za-z0-9_-]{1,64}"), "流程编码不合法");
        require(empty(draft.getListenerPath()) && empty(draft.getListenerType()), "不执行定义监听器");
        require((empty(draft.getDefConfig()) || "{}".equals(draft.getDefConfig())) && empty(draft.getExt())
            && (draft.getExtMap() == null || draft.getExtMap().isEmpty()),
            "原型不支持定义扩展配置；当前导出包含 " + DESIGNER_ONLY_FIELDS);
        require(draft.getInstance() == null && empty(draft.getFormPath()) && !"Y".equals(draft.getFormCustom()),
            "原型不支持实例或业务表单");
        require(draft.getNodeList() != null && !draft.getNodeList().isEmpty() && draft.getNodeList().size() <= 32,
            "节点数量必须在 1 到 32 之间");
        Map<String, List<String>> graph = new LinkedHashMap<>();
        int edges = 0;
        int starts = 0;
        int ends = 0;
        for (NodeJson node : draft.getNodeList()) {
            require(node != null && node.getNodeType() != null && Set.of(0, 1, 2, 3).contains(node.getNodeType()),
                "原型仅支持开始、结束、普通审批和排他网关");
            require(node.getNodeCode() != null && node.getNodeCode().matches("[A-Za-z0-9_-]{1,64}"), "节点编码不合法");
            require(!graph.containsKey(node.getNodeCode()), "节点编码重复");
            require(empty(node.getListenerPath()) && empty(node.getListenerType()), "不执行节点监听器");
            require(empty(node.getNodeConfig()) && empty(node.getEventType()) && empty(node.getEventName())
                && empty(node.getAttachedToNodeCode()) && node.getInterrupting() == null, "不支持节点配置或事件");
            require(empty(node.getCooperateType()) && (empty(node.getNodeRatio()) || "0".equals(node.getNodeRatio()))
                && empty(node.getAnyNodeSkip()), "原型不支持协作和任意跳转");
            require((empty(node.getExt()) || "[]".equals(node.getExt())) && node.getExtMap().isEmpty()
                && empty(node.getFormPath())
                && !"Y".equals(node.getFormCustom()), "不支持节点扩展或业务表单");
            require(node.getNodeType() == 1
                ? SUPPORTED_PERMISSION_FLAGS.contains(node.getPermissionFlag())
                : empty(node.getPermissionFlag()), "仅支持演示用户办理人");
            starts += node.getNodeType() == 0 ? 1 : 0;
            ends += node.getNodeType() == 2 ? 1 : 0;
            List<String> targets = new ArrayList<>();
            require(node.getSkipList() != null, "节点出口必须是数组");
            for (SkipJson edge : node.getSkipList()) {
                require(edge != null && node.getNodeCode().equals(edge.getNowNodeCode()), "连线来源不合法");
                require(SkipType.PASS.getKey().equals(edge.getSkipType()), "原型仅支持通过连线");
                String condition = edge.getSkipCondition();
                require(empty(condition) || condition.matches("(eq|ne|gt|ge|lt|le)@@[A-Za-z][A-Za-z0-9_]*\\|[A-Za-z0-9_.-]+"),
                    "仅支持内置变量比较，不执行业务表达式");
                require(edge.getNextNodeCode() != null, "缺少连线目标");
                require(edge.getNextNodeCode().matches("[A-Za-z0-9_-]{1,64}"), "连线目标编码不合法");
                targets.add(edge.getNextNodeCode());
                edges++;
            }
            if (node.getNodeType() == 0) {
                require(targets.size() == 1, "开始节点必须且只能有一条出口");
            } else if (node.getNodeType() == 2) {
                require(targets.isEmpty(), "结束节点不能有出口");
            } else if (node.getNodeType() == 1) {
                require(targets.size() == 1, "普通审批节点必须且只能有一条出口");
            } else {
                require(!targets.isEmpty(), "排他网关必须有出口");
            }
            graph.put(node.getNodeCode(), targets);
        }
        require(starts == 1 && ends == 1, "草稿必须包含唯一开始和结束节点");
        require(edges <= 64, "最多支持 64 条连线");
        Set<String> completed = new HashSet<>();
        for (String code : graph.keySet()) {
            visit(code, graph, new HashSet<>(), completed);
        }
        Set<String> reachable = new HashSet<>();
        collectReachable(graph.keySet().stream().filter(code -> draft.getNodeList().stream()
            .anyMatch(node -> code.equals(node.getNodeCode()) && node.getNodeType() == 0)).findFirst().orElseThrow()
            , graph, reachable);
        require(reachable.size() == graph.size(), "草稿包含从开始节点不可达的节点");
        String endCode = draft.getNodeList().stream().filter(node -> node.getNodeType() == 2)
            .map(NodeJson::getNodeCode).findFirst().orElseThrow();
        Map<String, List<String>> reverse = new LinkedHashMap<>();
        graph.forEach((source, targets) -> targets.forEach(target ->
            reverse.computeIfAbsent(target, key -> new ArrayList<>()).add(source)));
        Set<String> reachesEnd = new HashSet<>();
        collectReachable(endCode, reverse, reachesEnd);
        require(reachesEnd.size() == graph.size(), "草稿包含无法到达结束节点的节点");
    }

    private static void collectReachable(String code, Map<String, List<String>> graph, Set<String> reachable) {
        if (!reachable.add(code)) {
            return;
        }
        for (String target : graph.getOrDefault(code, List.of())) {
            collectReachable(target, graph, reachable);
        }
    }

    private static String nodePermissionUser(DefJson draft) {
        return draft.getNodeList().stream().filter(node -> node.getNodeType() == 1)
            .map(NodeJson::getPermissionFlag).findFirst()
            .map(flag -> "simulation-user".equals(flag) ? flag : flag.substring("user:".length()))
            .orElseThrow(() -> new IllegalArgumentException("缺少普通审批节点"));
    }

    private static void visit(String code, Map<String, List<String>> graph, Set<String> active, Set<String> completed) {
        require(graph.containsKey(code), "连线目标不存在");
        if (completed.contains(code)) {
            return;
        }
        require(active.add(code), "原型不支持循环流程");
        for (String target : graph.get(code)) {
            visit(target, graph, active, completed);
        }
        active.remove(code);
        completed.add(code);
    }

    private static boolean empty(String value) {
        return value == null || value.isBlank();
    }

    private static void require(boolean supported, String message) {
        if (!supported) {
            throw new IllegalArgumentException(message);
        }
    }

    private static Map<String, Object> failure(String code, Exception exception) {
        return Map.of("success", false, "code", code, "message", String.valueOf(exception.getMessage()),
            "sessionDiscarded", true);
    }
}
