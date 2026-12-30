# Marketing Platform

一个基于 Spring Boot 和 MySQL 的营销抽奖服务。当前实现从策略查询、按消费积分选奖到库存扣减和抽奖记录入库的完整流程。客户端可以用同一请求号安全重试，查询首次确定的奖励。

黑名单和消费积分由服务端模拟，解锁次数来自已提交的抽奖记录。服务只记录奖励结果，尚未接入外部账户发放。

## 架构演进

| 版本 | 实现与取舍 |
| --- | --- |
| `s1-v1-naive` | 单模块三层架构，逐项累加权重选奖，用条件分支判断资格。MySQL 条件更新防超卖，请求号唯一索引配合事务回滚实现幂等。 |
| `s1-v2-refactor` | 保持接口、数据表和事务边界不变。用内存前缀和表与二分查找选奖，无状态责任链处理黑名单和消费档位，后置规则树处理解锁、库存和兜底。 |

查看 [第 1 阶段复盘](docs/stage-1-review.md)，了解 17,000 个随机位置的等价性验证、并发回滚测试和 MyBatis 一级缓存问题。

## 快速启动

准备 JDK 8、Maven 3.8.8 和 MySQL 8.0。项目使用 Spring Boot 2.7.12 和 MyBatis Starter 2.1.4，无需 Redis 或消息队列。

### 1. 初始化开发库

使用独立的空 MySQL 开发实例。登录 MySQL 客户端，从项目根目录依次执行以下命令。也可在数据库工具中选择同名库，按顺序运行 [建表脚本](sql/01_schema.sql) 和 [初始数据脚本](sql/02_test_data.sql)。

```sql
CREATE DATABASE marketing_platform CHARACTER SET utf8mb4;
USE marketing_platform;
SOURCE sql/01_schema.sql
SOURCE sql/02_test_data.sql
```

初始脚本写入策略 `1002` 和 5 个奖品，仅首次运行。请勿在已有业务数据的库中重复导入。

### 2. 配置连接并启动

为运行 Maven 的终端设置 `SPRING_DATASOURCE_USERNAME` 和 `SPRING_DATASOURCE_PASSWORD`。默认连接 `127.0.0.1:3306/marketing_platform`，如需更改地址或端口，使用 `SPRING_DATASOURCE_URL` 指定完整 JDBC URL。请勿将凭据写入仓库。

**集成测试会修改库存、插入和清理记录，只在独立开发库执行。** 在项目根目录运行以下命令，验证通过后启动服务。

```sh
mvn clean verify
mvn spring-boot:run
```

### 3. 验证接口

服务默认监听 `127.0.0.1:8080`。在另一个终端使用 curl 查询策略并发起抽奖，以下示例使用 Bash。

```sh
curl -i http://127.0.0.1:8080/api/lottery/strategies/1002
curl -i -H 'Content-Type: application/json' \
  -d '{"requestId":"demo-001","userId":"U104","strategyId":1002}' \
  http://127.0.0.1:8080/api/lottery/draw
```

`U104` 模拟累计消费 3000 积分的用户。原样重复第二条命令会返回首次结果，不会再次扣库存。保持 `requestId` 不变并改用 `U102` 会得到 HTTP 409。要发起新一次抽奖，请更换 `requestId`。
