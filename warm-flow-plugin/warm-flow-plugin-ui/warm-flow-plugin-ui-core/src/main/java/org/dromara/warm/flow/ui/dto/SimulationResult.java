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
package org.dromara.warm.flow.ui.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 设计器试运行结果。
 *
 * @author may
 */
@Getter
@Setter
public class SimulationResult {

    /**
     * 试运行是否成功完成本次请求。
     */
    private boolean success;

    /**
     * 失败分类。
     */
    private String code;

    /**
     * 失败原因。
     */
    private String message;

    /**
     * 当前流程状态。
     */
    private String flowStatus;

    /**
     * 已模拟办理的节点。
     */
    private List<String> visitedTasks;

    /**
     * 引擎历史轨迹。
     */
    private List<SimulationTrace> trace;

    /**
     * 实际经过的连线，含网关自动路由。
     */
    private List<SimulationRoute> route;

    /**
     * 当前待办节点编码。
     */
    private List<String> pendingNodes;

    /**
     * 试运行限制说明。
     */
    private List<String> limitations;
}
