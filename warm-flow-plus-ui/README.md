<p align="center">
	<img alt="logo" src="https://foruda.gitee.com/images/1726820610127990120/c8c5f3a4_2218307.png" width="100">
</p>
<h1 align="center" style="margin: 30px 0 30px; font-weight: bold;">warm-flow-plus工作流 v2.1.2</h1>
<p align="center">
	<a href="https://gitee.com/sgs98/warm-flow-plus/stargazers"><img src="https://gitee.com/sgs98/warm-flow-plus/badge/star.svg?theme=dark"></a>
</p>

## 介绍

warm-flow-plus国产工作流引擎🎉，其特点简洁轻量，五脏俱全，灵活扩展性强，是一个可通过jar引入设计器的工作流。

1. 简洁易用：核心 8 张表（事件能力默认关闭），代码量少，可快速上手和集成
2. 审批功能：支持通过、退回、任意跳转、转办、终止、会签、票签、委派和加减签、互斥和并行网关
3. 监听器与流程变量：支持五种监听器，可应对不同场景，灵活可扩展，参数传递，动态权限
4. 流程图：流程引擎自带流程图，可在不集成流程设计器情况下使用
5. 条件表达式：内置常见的和spel条件表达式，并且支持自定义扩展
6. 办理人表达式：内置${handler}和spel格式的表达式，可满足不同场景，灵活可扩展
7. orm框架扩展：当前仓库维护 MyBatis、MyBatis-Plus，Mybatis-Flex、Jpa、BeetlSql 等由社区扩展提供，扩展方便
8. 数据库支持：目前支持MySQL、Oracle、PostgreSQL 和 SQL Server，后续会继续支持其他数据库或者国产数据库
9. 多租户与软删除：流程引擎自身维护多租户和软删除实现，也可使用对应orm框架的实现方式
10. 支持角色、部门和用户等权限配置
11. 支持spring
12. jdk17起步,兼容java17和java21
13. 提供基于 RuoYi-Vue-Plus 封装的实战项目，很实用

```shell
希望一键三连，你的⭐️ Star ⭐️是我持续开发的动力，项目也活的更长
```
## 前端运行

```bash

# 安装依赖
yarn --registry=https://registry.npmmirror.com

# 启动服务
yarn dev

# 构建生产环境
yarn build:prod

# 将最新 dist 同步到设计器插件
yarn sync:plugin

# 前端访问地址 http://localhost:8083
```

前端不属于 Maven 反应堆，`mvn clean install` 不会重新编译 Vue 源码。修改设计器后，必须先构建并同步，再从仓库根安装插件：

```bash
mvn -pl warm-flow-plus-plugin/warm-flow-plus-plugin-ui/warm-flow-plus-plugin-vue3-ui -am -DskipTests install
```

`sync:plugin` 会检查源码和构建配置是否比 `dist/index.html` 更新，过期时拒绝同步，避免把旧页面打进 jar。宿主依赖本地 Maven 插件时，安装后需重启宿主，并重新打开设计器；有未保存的流程修改时请先保存或导出备份。
