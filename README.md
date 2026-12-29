# marketing-platform

一个单模块的营销业务练习项目。当前版本只验证 Spring Boot 启动和 MySQL 连接，尚未实现业务接口，也不需要业务表。

## 本地运行

使用 JDK 8、Maven 3.8.8 和 MySQL 8.0。默认连接本机 3306 端口的 `marketing_platform` 库。

1. 在本机 MySQL 中创建数据库，给开发账号授予该库所需的权限。

   ```sql
   CREATE DATABASE IF NOT EXISTS marketing_platform CHARACTER SET utf8mb4;
   ```

2. 在运行 Maven 的进程中设置 `SPRING_DATASOURCE_USERNAME` 和 `SPRING_DATASOURCE_PASSWORD`。数据库端口不同时，可设置 `SPRING_DATASOURCE_URL` 覆盖默认连接地址。

   也可以在项目根目录下创建仅供本机使用的 `config/application-local.properties`，配置 `spring.datasource.username`、`spring.datasource.password` 和可选的 `spring.datasource.url`，并设置 `SPRING_PROFILES_ACTIVE=local`。该文件不参与打包和版本管理。

3. 在项目根目录运行测试和启动命令。

   ```sh
   mvn clean verify
   mvn spring-boot:run
   ```

测试会在随机端口启动 Web 服务，检查当前数据库名，并断言 `SELECT 1` 返回 `1`。测试只读，不会创建或修改业务表。

应用默认监听 `127.0.0.1:8080`。当前没有注册首页，访问根路径会返回 HTTP 404。可通过启动日志确认服务就绪，按 Ctrl+C 停止。
