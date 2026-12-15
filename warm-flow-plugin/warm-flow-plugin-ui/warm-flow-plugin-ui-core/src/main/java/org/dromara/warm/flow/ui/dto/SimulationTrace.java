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

/**
 * 试运行历史轨迹。
 *
 * @author may
 */
@Getter
@Setter
public class SimulationTrace {

    /**
     * 办理节点编码。
     */
    private String nodeCode;

    /**
     * 流转目标节点编码。
     */
    private String targetNodeCode;

    /**
     * 流转类型。
     */
    private String skipType;

    /**
     * 流转后的流程状态。
     */
    private String flowStatus;
}
