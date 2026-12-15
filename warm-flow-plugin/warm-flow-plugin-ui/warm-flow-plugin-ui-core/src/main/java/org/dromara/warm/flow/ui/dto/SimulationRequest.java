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
import org.dromara.warm.flow.core.dto.DefJson;

import java.util.List;
import java.util.Map;

/**
 * 设计器试运行请求。
 *
 * @author may
 */
@Getter
@Setter
public class SimulationRequest {

    /**
     * 当前设计器草稿，不需要先保存。
     */
    private DefJson draft;

    /**
     * 本次试运行的流程变量。
     */
    private Map<String, Object> variables;

    /**
     * 按顺序模拟办理的节点编码。
     */
    private List<String> actions;
}
