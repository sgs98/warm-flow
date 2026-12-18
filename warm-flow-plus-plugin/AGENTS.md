# AGENTS.md — warm-flow-plus-plugin 模块规则

> 本文件只写 `warm-flow-plus-plugin` 的差异化规则。通用工程与编码规范以仓库根 [`../AGENTS.md`](../AGENTS.md) 为准；规则优先级见根
`AGENTS.md`「规则优先级」。

## 模块职责

引擎的可插拔扩展实现，按扩展点分三类：

- `warm-flow-plus-plugin-modes`：Spring 框架模式与 SpEL 表达式实现（`ConditionStrategySpel`、`VoteSignStrategySpel`、
  `HandlerStrategySpel` 等，含 `SpelHelper` / 安全方法解析）。
- `warm-flow-plus-plugin-json`：`JsonConvert` 的 SPI 实现。`*-json-v1`（`JsonConvertSnack`/`Snack4`/`Jackson`/`FastJson`/
  `Gson`）；`*-json-jackson3`。包根 `org.dromara.warm.plugin.json`。
- `warm-flow-plus-plugin-ui`：设计器 / 流程图后端。`*-ui-core`（`service` / `dto` / `vo`）、`*-ui-sb-web`（Spring controller）、
  `*-vue3-ui`（打包前端资源）。包根 `org.dromara.warm.flow.ui`。

## 改动前必读

- 根 [`../AGENTS.md`](../AGENTS.md)「架构与扩展机制」「兼容性红线」「扩展开发指引」。
- core 的 `strategy`（含 `strategy/condition`） / `spi.Listener` / `json.JsonConvert` 接口，以及 `service/event.EventPublisher`；改表达式策略前先读 core 默认实现与 Spring 实现。

## 高风险点（按 L2）

- **SPI 注册一致**：新增 / 改 JSON 实现必须同步 `META-INF/services/org.dromara.warm.flow.core.json.JsonConvert`；
  `WarmFlow` 配置加载时通过 `ServiceLoaderUtil.loadFirst` 取首个实现赋给 `FlowEngine.jsonConvert`（见 `WarmFlow.spiLoad()`），注意实现优先级与 classpath 唯一性。
- **表达式安全**：SpEL 涉及脚本执行，沿用现有 `SafeMethodResolver` / `SafeTypeLocator` 等安全约束，**不要放开任意方法 /
  类型调用**，避免表达式注入风险。
- **双模式 UI**：经典模式与仿钉钉模式都要兼顾，前端资源放 `*-vue3-ui`。
- **JSON 兼容**：不同 JSON 库对日期 / null / 泛型 / 多态序列化差异要与引擎实体约定一致，避免下游切换 JSON 库后行为变化。
- **消息发布扩展**：`EventPublisher` 由 core 在事件事务内同步调用；投递失败必须抛异常让事件进入重试，可靠投递 / 去重由宿主在实现里接 Outbox，不要在插件内静默吞异常。

## 聚焦验证

```bash
# 按被改子模块替换路径
mvn -f warm-flow-plus-plugin/warm-flow-plus-plugin-json/warm-flow-plus-plugin-json-v1/pom.xml -DskipTests compile
mvn -f warm-flow-plus-plugin/warm-flow-plus-plugin-modes/warm-flow-plus-plugin-modes-sb/pom.xml -DskipTests compile
```

涉及 SPI / 表达式 / UI 契约时，确认注册文件与对应 Spring 实现同步。
