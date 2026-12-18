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
package org.dromara.warm.flow.ui.service;

import org.dromara.warm.flow.ui.dto.SimulationRequest;
import org.dromara.warm.flow.ui.dto.SimulationResult;

/**
 * 设计器试运行扩展点，由宿主提供隔离执行实现。
 *
 * @author may
 */
public interface FlowSimulationService {

    /**
     * 使用当前设计器草稿执行一次试运行。
     *
     * @param request 试运行请求
     * @return 试运行结果
     */
    SimulationResult simulate(SimulationRequest request);
}
