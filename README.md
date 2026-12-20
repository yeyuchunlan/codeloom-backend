# CodeLoom Backend

CodeLoom 是一个 AI 应用生成平台。用户通过与 AI 多轮对话，生成 HTML 页面、多文件页面或完整的 Vue 项目，并支持实时预览、部署、应用管理、用户管理与会话事件管理。

本仓库为后端服务，通过 SSE 向前端流式返回对话与生成状态。

## 技术栈

- Java 21、Spring Boot 3.5
- MyBatis-Flex、MySQL
- Redis（Spring Session、会话记忆与回放）
- LangChain4j + DeepSeek（流式对话、推理、路由三类模型）
- Knife4j / OpenAPI 3（接口文档）
- 腾讯云 COS（应用封面、用户头像）
- Pixabay、腾讯文搜图、unDraw（图片搜索）；DeepSeek Search/Fetch（联网搜索与网页阅读）

## 目录结构

```
src/main/java/com/yeyuchunlan/codeloombackend
├── ai              # AI 服务与工具调用
├── aop             # 权限、限流等切面
├── config          # 配置类
├── controller      # 接口层
├── core            # 代码生成、构建、截图等核心流程
├── manager         # COS、文件等基础设施封装
├── mapper          # MyBatis-Flex Mapper
├── model           # 实体、DTO、VO
├── service         # 业务层
├── task            # 定时清理任务
└── ratelimit       # 限流组件

src/main/resources
├── application.yml          # 公共配置（端口、连接池、记忆窗口等）
├── application-local.yml    # 本地敏感配置（不提交，见下方模板）
├── mapper                   # XML 映射
└── prompt                   # 代码生成系统提示词

deploy/                      # Docker 与 Nginx 部署配置
sql/create_table.sql         # 建库建表脚本
```

## 快速开始

### 1. 环境要求

- JDK 21
- MySQL 8.x
- Redis 6+
- Node.js（生成 Vue 项目时需要执行构建）
- Chromium + ChromeDriver（部署截图时需要，本地开发可暂不配置）

### 2. 初始化数据库

```bash
mysql -u root -p < sql/create_table.sql
```

默认库名为 `code_loom`。

### 3. 准备本地配置

```bash
cp src/main/resources/application-local.yml.example src/main/resources/application-local.yml
```

然后按需填写 `application-local.yml` 中的 API Key。MySQL / Redis 的连接信息在 `application.yml` 中，默认账号密码为 `root / 123456`、Redis 无密码，请按本机环境修改。

### 4. 启动

```bash
# Linux / macOS
./mvnw spring-boot:run

# Windows
mvnw.cmd spring-boot:run
```

默认端口 `8123`，上下文路径 `/api`。

- 接口文档：http://localhost:8123/api/doc.html
- 健康检查：http://localhost:8123/api/health

## 配置说明

`application.yml` 中默认 `spring.profiles.active=local`，敏感配置放在 `application-local.yml`（已在 `.gitignore` 中忽略）。

| 配置项 | 用途 | 是否必需 |
| --- | --- | --- |
| `langchain4j.open-ai.*.api-key` | DeepSeek API Key，流式对话 / 推理 / 路由模型 | 是 |
| `deepseek.search.api-key` | DeepSeek 联网搜索（按成功请求计费） | 使用搜索工具时必需 |
| `cos.client.host/secretId/secretKey/region/bucket` | 腾讯云 COS，用于封面、头像上传与清理 | 使用上传功能时必需 |
| `pixabay.api-key` | Pixabay 图片搜索 | 使用图片搜索时必需 |
| `langchain4j.open-ai.vision-chat-model.api-key` | 阿里云百炼视觉理解（搜图视觉重排） | 使用图片搜索时必需 |

会话记忆窗口、上传大小、构建并发、部署域名前缀、清理任务等业务参数集中在 `codeloom.*` 下，可按需调整。

## 部署

`deploy/` 目录包含生产部署所需文件：

- `Dockerfile`：基础镜像（JDK 21、Chromium、Node.js）
- `docker-compose.yml`：后端容器编排
- `config/application-prod.yml`：生产配置（通过环境变量注入密钥）
- `nginx-site.conf`：Nginx 反代与静态产物配置（SSE 不缓冲、不压缩）
- `.env.example`：环境变量模板

```bash
cd deploy
cp .env.example .env
# 填写 .env 中的数据库、Redis、DeepSeek、COS、Knife4j 等变量
# 将打包好的 jar 放到 deploy/app/app.jar
docker compose up -d --build
```

## License

[MIT](LICENSE)
