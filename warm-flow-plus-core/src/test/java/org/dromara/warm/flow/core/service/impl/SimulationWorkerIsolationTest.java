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
package org.dromara.warm.flow.core.service.impl;

import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.enums.FlowStatus;
import org.dromara.warm.flow.core.invoker.FrameInvoker;
import org.dromara.warm.flow.core.json.JsonConvert;
import org.dromara.warm.flow.core.test.FlatJsonConvert;
import org.dromara.warm.flow.core.test.simulation.SimulationWorkerPrototype;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 试运行第一阶段原型：独立 JVM 执行草稿，不替换宿主引擎装配。
 *
 * @author may
 */
class SimulationWorkerIsolationTest {

    @TempDir
    Path temporaryDirectory;

    private final FlatJsonConvert json = new FlatJsonConvert();

    @Test
    void childProcessRunsDraftWithoutChangingHostEngine() throws Exception {
        FrameInvoker<?> previousInvoker = FrameInvoker.frameInvoker;
        JsonConvert previousJson = FlowEngine.jsonConvert;
        Object hostService = new Object();
        FrameInvoker.frameInvoker = new FrameInvoker<>();
        FrameInvoker.<Object>setBeanFunction(type -> hostService);
        FlowEngine.jsonConvert = json;
        try {
            Map<String, Object> request = request(5000, List.of("apply", "a1"));
            String original = json.objToStr(request);
            Map<String, Object> result = runWorker(request);

            assertEquals(true, result.get("success"), result.toString());
            assertEquals(List.of("apply", "a1"), result.get("visitedTasks"));
            assertEquals(FlowStatus.FINISHED.getKey(), result.get("flowStatus"));
            assertEquals(List.of(), result.get("pendingNodes"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> trace = (List<Map<String, Object>>) result.get("trace");
            assertEquals(List.of("start", "apply", "a1"),
                trace.stream().map(step -> step.get("nodeCode")).toList());
            assertEquals("a1", trace.get(1).get("targetNodeCode"));
            assertEquals(original, json.objToStr(request), "宿主草稿不得被改写");
            assertSame(hostService, FrameInvoker.getBean(Object.class));
            assertSame(json, FlowEngine.jsonConvert);
        } finally {
            FlowEngine.jsonConvert = previousJson;
            FrameInvoker.frameInvoker = previousInvoker;
        }
    }

    @Test
    void workerStopsAtHumanTaskInsteadOfAutomaticallyApprovingIt() throws Exception {
        Map<String, Object> result = runWorker(request(5000, List.of("apply")));

        assertEquals(true, result.get("success"), result.toString());
        assertEquals(List.of("apply"), result.get("visitedTasks"));
        assertEquals(List.of("a1"), result.get("pendingNodes"));
        assertFalse(FlowStatus.FINISHED.getKey().equals(result.get("flowStatus")));
    }

    @Test
    void actionHistoryCanBeReplayedAsIndependentInteractiveSteps() throws Exception {
        Map<String, Object> start = runWorker(request(5000, List.of()));
        assertEquals(List.of("apply"), start.get("pendingNodes"));
        assertEquals("apply", ((Map<?, ?>) ((List<?>) start.get("trace")).get(0)).get("targetNodeCode"));

        Map<String, Object> afterFirstApproval = runWorker(request(5000, List.of("apply")));
        assertEquals(List.of("a1"), afterFirstApproval.get("pendingNodes"));
        assertEquals("a1", ((Map<?, ?>) ((List<?>) afterFirstApproval.get("trace")).get(1))
            .get("targetNodeCode"), afterFirstApproval.get("trace").toString());

        Map<String, Object> afterSecondApproval = runWorker(request(5000, List.of("apply", "a1")));
        assertEquals(List.of("apply", "a1"), afterSecondApproval.get("visitedTasks"));
        assertEquals(List.of(), afterSecondApproval.get("pendingNodes"));
        assertEquals(FlowStatus.FINISHED.getKey(), afterSecondApproval.get("flowStatus"));
    }

    @Test
    void concurrentWorkersUseSeparateDraftsAndVariables() throws Exception {
        Worker first = startWorker(request(5000, List.of("apply", "a1")));
        try {
            Worker second = startWorker(request(9000, List.of("apply", "b1")));
            try {
                Map<String, Object> firstResult = await(first);
                Map<String, Object> secondResult = await(second);

                assertEquals(true, firstResult.get("success"), firstResult.toString());
                assertEquals(true, secondResult.get("success"), secondResult.toString());
                assertEquals(List.of("apply", "a1"), firstResult.get("visitedTasks"));
                assertEquals(List.of("apply", "b1"), secondResult.get("visitedTasks"));
                assertEquals(FlowStatus.FINISHED.getKey(), firstResult.get("flowStatus"));
                assertEquals(FlowStatus.FINISHED.getKey(), secondResult.get("flowStatus"));
            } finally {
                stop(second.process());
            }
        } finally {
            stop(first.process());
        }
    }

    @Test
    void missingConditionVariableFailsWithoutReturningPartialState() throws Exception {
        Map<String, Object> request = request(5000, List.of("apply"));
        request.put("variables", Map.of());

        Map<String, Object> result = runWorker(request);

        assertEquals(false, result.get("success"));
        assertEquals("EXECUTION_FAILED", result.get("code"));
        assertFalse(result.containsKey("flowStatus"));
    }

    @Test
    void externalHooksAndUnsupportedNodesAreRejected() throws Exception {
        for (Map<String, Object> external : List.<Map<String, Object>>of(
            Map.of("listenerType", "create", "listenerPath", "com.example.BusinessListener"),
            Map.of("nodeType", 6),
            Map.of("nodeConfig", "{\"copy\":{\"handlers\":[\"user:1\"]}}"),
            Map.of("permissionFlag", "#{@business.users()}"),
            Map.of("eventType", "TIMER_CATCH"),
            Map.of("formCustom", "Y", "formPath", "/business/form"))) {
            Map<String, Object> request = request(5000, List.of());
            nodes(request).get(1).putAll(external);

            Map<String, Object> result = runWorker(request);

            assertEquals(false, result.get("success"), external.toString());
            assertEquals("UNSUPPORTED_DRAFT", result.get("code"), result.toString());
        }
    }

    @Test
    void businessConditionsAndInvalidActionsAreNotSilentlySkipped() throws Exception {
        Map<String, Object> request = request(5000, List.of());
        nodes(request).get(2).put("skipList", List.of(
            edge("gate", "a1", "#{@business.approved()}"), edge("gate", "b1", null)));
        assertEquals("UNSUPPORTED_DRAFT", runWorker(request).get("code"));

        Map<String, Object> invalid = runWorker(request(5000, List.of("b1")));
        assertEquals(false, invalid.get("success"));
        assertEquals("EXECUTION_FAILED", invalid.get("code"));
    }

    @Test
    void definitionListenerIsRejectedBeforeLoadingItsClass() throws Exception {
        Map<String, Object> request = request(5000, List.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> draft = (Map<String, Object>) request.get("draft");
        draft.put("listenerType", "start");
        draft.put("listenerPath", "com.example.BusinessListener");

        Map<String, Object> result = runWorker(request);

        assertEquals("UNSUPPORTED_DRAFT", result.get("code"));
        assertEquals("不执行定义监听器", result.get("message"));
    }

    @Test
    void loopsAndOversizedRequestsAreRejected() throws Exception {
        Map<String, Object> cyclic = request(5000, List.of());
        nodes(cyclic).get(3).put("skipList", List.of(edge("a1", "apply", null)));
        Map<String, Object> cycleResult = runWorker(cyclic);
        assertEquals("UNSUPPORTED_DRAFT", cycleResult.get("code"));
        assertEquals("原型不支持循环流程", cycleResult.get("message"));

        Map<String, Object> oversized = request(5000, List.of());
        oversized.put("variables", Map.of("payload", "x".repeat(65536)));
        Map<String, Object> sizeResult = runWorker(oversized);
        assertEquals("UNSUPPORTED_DRAFT", sizeResult.get("code"));
        assertEquals("请求超过 64 KiB", sizeResult.get("message"));

        Object nested = "value";
        for (int index = 0; index < 33; index++) {
            nested = Map.of("nested", nested);
        }
        Map<String, Object> deeplyNested = request(5000, List.of());
        deeplyNested.put("variables", Map.of("payload", nested));
        Map<String, Object> depthResult = runWorker(deeplyNested);
        assertEquals("UNSUPPORTED_DRAFT", depthResult.get("code"));
        assertEquals("JSON 嵌套超过 32 层", depthResult.get("message"));

        Map<String, Object> disconnected = request(5000, List.of());
        nodes(disconnected).add(node("orphan", 1, List.of(edge("orphan", "end", null))));
        assertEquals("草稿包含从开始节点不可达的节点", runWorker(disconnected).get("message"));

        Map<String, Object> invalidEnd = request(5000, List.of());
        nodes(invalidEnd).get(5).put("skipList", List.of(edge("end", "apply", null)));
        assertEquals("结束节点不能有出口", runWorker(invalidEnd).get("message"));

        Map<String, Object> malformed = runWorkerInput("{\"draft\":".getBytes(StandardCharsets.UTF_8));
        assertEquals("UNSUPPORTED_DRAFT", malformed.get("code"));
    }

    @Test
    void invalidGraphStructureIsRejectedBeforeExecution() throws Exception {
        Map<String, Object> duplicate = request(5000, List.of());
        nodes(duplicate).get(4).put("nodeCode", "a1");
        assertEquals("节点编码重复", runWorker(duplicate).get("message"));

        Map<String, Object> missingTarget = request(5000, List.of());
        nodes(missingTarget).get(3).put("skipList", List.of(edge("a1", "missing", null)));
        assertEquals("连线目标不存在", runWorker(missingTarget).get("message"));

        Map<String, Object> missingExit = request(5000, List.of());
        nodes(missingExit).get(3).put("skipList", List.of());
        assertEquals("普通审批节点必须且只能有一条出口", runWorker(missingExit).get("message"));
    }

    @Test
    void jsonDepthValidationIgnoresBracketsInsideStrings() throws Exception {
        Map<String, Object> request = request(5000, List.of());
        request.put("variables", Map.of("amount", 5000, "text", "[{}]".repeat(100)));

        Map<String, Object> result = runWorker(request);

        assertEquals(true, result.get("success"), result.toString());
        assertEquals(List.of("apply"), result.get("pendingNodes"));
    }

    private Map<String, Object> runWorker(Map<String, Object> request) throws Exception {
        return runWorkerInput(json.objToStr(request).getBytes(StandardCharsets.UTF_8));
    }

    private Map<String, Object> runWorkerInput(byte[] request) throws Exception {
        Worker worker = startWorker(request);
        try {
            return await(worker);
        } finally {
            stop(worker.process());
        }
    }

    private Worker startWorker(Map<String, Object> request) throws Exception {
        return startWorker(json.objToStr(request).getBytes(StandardCharsets.UTF_8));
    }

    private Worker startWorker(byte[] request) throws Exception {
        Path output = temporaryDirectory.resolve(UUID.randomUUID() + ".out");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        ProcessBuilder builder = new ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx128m", "-cp", classpath,
            SimulationWorkerPrototype.class.getName());
        builder.directory(temporaryDirectory.toFile());
        builder.environment().clear();
        builder.redirectErrorStream(true).redirectOutput(output.toFile());
        Process process = builder.start();
        try (OutputStream input = process.getOutputStream()) {
            input.write(request);
        } catch (Exception exception) {
            stop(process);
            throw exception;
        }
        return new Worker(process, output);
    }

    private Map<String, Object> await(Worker worker) throws Exception {
        assertTrue(worker.process().waitFor(20, TimeUnit.SECONDS), "模拟 Worker 执行超时");
        String output = Files.readString(worker.output());
        assertEquals(0, worker.process().exitValue(), output);
        List<String> results = output.lines()
            .filter(line -> line.startsWith(SimulationWorkerPrototype.RESULT_PREFIX)).toList();
        assertEquals(1, results.size(), output);
        return json.strToMap(results.get(0).substring(SimulationWorkerPrototype.RESULT_PREFIX.length()));
    }

    private void stop(Process process) throws InterruptedException {
        if (process.isAlive()) {
            process.destroyForcibly();
            assertTrue(process.waitFor(5, TimeUnit.SECONDS), "模拟 Worker 未释放");
        }
    }

    private Map<String, Object> request(int amount, List<String> actions) {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("id", 123456);
        draft.put("flowCode", "simulation-draft");
        draft.put("flowName", "未保存的试运行草稿");
        draft.put("isPublish", 0);
        draft.put("nodeList", new ArrayList<>(List.of(
            node("start", 0, List.of(edge("start", "apply", null))),
            node("apply", 1, List.of(edge("apply", "gate", null))),
            node("gate", 3, List.of(edge("gate", "a1", "eq@@amount|5000"),
                edge("gate", "b1", "eq@@amount|9000"))),
            node("a1", 1, List.of(edge("a1", "end", null))),
            node("b1", 1, List.of(edge("b1", "end", null))),
            node("end", 2, List.of()))));
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("draft", draft);
        request.put("variables", Map.of("amount", amount));
        request.put("actions", actions);
        return request;
    }

    private Map<String, Object> node(String code, int type, List<Map<String, Object>> edges) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("nodeCode", code);
        node.put("nodeName", code);
        node.put("nodeType", type);
        if (type == 1) {
            node.put("permissionFlag", "simulation-user");
        }
        node.put("skipList", edges);
        return node;
    }

    private Map<String, Object> edge(String from, String to, String condition) {
        Map<String, Object> edge = new LinkedHashMap<>();
        edge.put("nowNodeCode", from);
        edge.put("nextNodeCode", to);
        edge.put("skipType", "PASS");
        if (condition != null) {
            edge.put("skipCondition", condition);
        }
        return edge;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> nodes(Map<String, Object> request) {
        return (List<Map<String, Object>>) ((Map<String, Object>) request.get("draft")).get("nodeList");
    }

    private record Worker(Process process, Path output) {
    }
}
