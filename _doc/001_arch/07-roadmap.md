# github-api → 自研 GitHub REST 迁移路线图

> z-util-devops-git 切换 GitHub REST 入口的工程级迁接表。
>
> **状态**：全部端点已落地（`[x]` 即实跑 + 测试绿）。底层先后走过 okhttp、现为 JDK 17 `java.net.http.HttpClient`（2026-12-30 OkHttp 全线退场，本层无第三方 HTTP 依赖）。
> 勾选规则：`[x]` = 已实跑 + 测试绿；`[ ]` = 未实现。

---

## 一、动机

`org.kohsuke:github-api`（hub4j）1.330 拖入的传递依赖树里，`commons-lang3 / okio / commons-codec / commons-io / jcabi-github / commons-compress` … 等 20+ 个 jar 长期位于 Dependabot HIGH 区。仓库**实测全 workspace 零代码消费方**（2026-10-01 扫 `com.zifang.util.devops` import 0 命中）。GitHub REST 本质只是「OAuth 头 + HTTP 调用 + JSON 解析」，本仓已有 z-util-parser-json 与 JDK `HttpClient`，自己实现一层更可控。

---

## 二、已落地的端点

| Wrapper | 方法 | HTTP 路径 | 响应字段映射 | 勾 |
|---------|------|-----------|--------------|---|
| `RepositoryApiWrapper` | `get(owner, repo)` / `get()` | `GET /repos/{owner}/{repo}` | `Repository.fromJson(o)` | [x] |
| `RepositoryApiWrapper` | `listBranches()` | `GET /repos/{owner}/{repo}/branches` | `Branch.fromJson(o).getName()` | [x] |
| `UserApiWrapper` | `getCurrentUser()` | `GET /user` | `User.fromJson(o)` | [x] |

地基：`com.zifang.util.devops.git.github.http.GithubHttpClient`
- 构造：`(baseUrl, token)` —— Enterprise 走 `config.getApiUrl()`
- 鉴权：构造时固化 `Authorization: token {token}` 头（等价旧 interceptor）；公共头 `Accept: application/vnd.github+json` + `X-GitHub-Api-Version: 2022-11-28`
- 高层 method：`getJsonObject(path)` / `getJsonArray(path)` / `postJson` / `patchJson` / `putJson` / `delete`
- 非 2xx 一律抛 `GithubHttpException`（继承 `IOException`，与原 github-api 语义对齐）
- 超时：连接 10s / 读取 30s

POJO（`com.zifang.util.devops.git.github.model`）：`Repository` / `User` / `Branch`
—— 仅覆盖已实跑端点字段；其它字段按下面表格逐步补全。

---

## 三、续接清单（按 wrapper 分组，逐项勾选）

### §repo — `RepositoryApiWrapper`

| 方法 | HTTP | 请求体 | 响应 | 勾 | 备注 |
|------|------|--------|------|------|------|
| `get(owner, repo)` / `get()` | `GET /repos/{owner}/{repo}` | — | `Repository` | [x] | v0 |
| `listBranches()` | `GET /repos/{owner}/{repo}/branches` | — | `List<String>` (name) | [x] | v0 |
| `create(name, desc, isPrivate)` | `POST /user/repos` | `{name,description,private}` | `Repository` | [x] | |
| `createOrgRepo(org, name, desc, isPrivate)` | `POST /orgs/{org}/repos` | 同上 | `Repository` | [x] | |
| `delete(owner, repo)` / `delete()` | `DELETE /repos/{owner}/{repo}` | — | — | [x] | |
| `listUserRepos(username)` | `GET /users/{username}/repos?per_page=100` | — | `List<Repository>` | [x] | |
| `listMyRepos()` | `GET /user/repos?per_page=100` | — | `List<Repository>` | [x] | |
| `fork()` | `POST /repos/{owner}/{repo}/forks` | — | `Repository` | [x] | |
| `listForks()` | `GET /repos/{owner}/{repo}/forks` | — | `List<Repository>` | [x] | |
| `listStargazers()` | `GET /repos/{owner}/{repo}/stargazers` | — | `List<User>` | [x] | |
| `search(keyword)` / `search(keyword, lang)` | `GET /search/repositories?q=...+language:...` | — | `List<Repository>` | [x] | |

### §user — `UserApiWrapper`

| 方法 | HTTP | 勾 |
|------|------|------|
| `getCurrentUser()` | `GET /user` | [x] |
| `get(login)` | `GET /users/{login}` | [x] |
| `listEmails()` | `GET /user/emails` | [x] |
| `listFollowers(login)` | `GET /users/{login}/followers` | [x] |
| `listFollowing(login)` | `GET /users/{login}/following` | [x] |

### §issue — `IssueApiWrapper`

| 方法 | HTTP | 勾 |
|------|------|------|
| `list(state)` | `GET /repos/{owner}/{repo}/issues?state=...` | [x] |
| `get(number)` | `GET /repos/{owner}/{repo}/issues/{number}` | [x] |
| `create(title, body)` | `POST /repos/{owner}/{repo}/issues` | [x] |
| `update(number, title, body)` | `PATCH /repos/{owner}/{repo}/issues/{number}` | [x] |
| `close(number)` / `reopen(number)` | `PATCH` with `state: closed/open` | [x] |
| `listComments(number)` | `GET /repos/{owner}/{repo}/issues/{number}/comments` | [x] |
| `addComment(number, body)` | `POST /repos/{owner}/{repo}/issues/{number}/comments` | [x] |

### §pr — `PullRequestApiWrapper`

| 方法 | HTTP | 勾 |
|------|------|------|
| `list(state)` | `GET /repos/{owner}/{repo}/pulls?state=...` | [x] |
| `get(number)` | `GET /repos/{owner}/{repo}/pulls/{number}` | [x] |
| `create(title, head, base)` | `POST /repos/{owner}/{repo}/pulls` | [x] |
| `merge(number, msg)` | `PUT /repos/{owner}/{repo}/pulls/{number}/merge` | [x] |
| `close(number)` | `PATCH` with `state: closed` | [x] |
| `listReviews(number)` | `GET /repos/{owner}/{repo}/pulls/{number}/reviews` | [x] |
| `submitReview(number, body, state)` | `POST .../reviews` | [x] |
| `listFiles(number)` | `GET /repos/{owner}/{repo}/pulls/{number}/files` | [x] |

### §release — `ReleaseApiWrapper`

| 方法 | HTTP | 勾 |
|------|------|------|
| `list()` | `GET /repos/{owner}/{repo}/releases` | [x] |
| `getLatest()` | `GET /repos/{owner}/{repo}/releases/latest` | [x] |
| `getByTag(tag)` | `GET /repos/{owner}/{repo}/releases/tags/{tag}` | [x] |
| `create(tag, name, body)` | `POST /repos/{owner}/{repo}/releases` | [x] |
| `delete(id)` | `DELETE /repos/{owner}/{repo}/releases/{id}` | [x] |

### §org — `OrganizationApiWrapper`

| 方法 | HTTP | 勾 |
|------|------|------|
| `get(org)` / `get()` | `GET /orgs/{org}` | [x] |
| `listMembers()` | `GET /orgs/{org}/members` | [x] |
| `listRepos()` | `GET /orgs/{org}/repos` | [x] |
| `listTeams()` | `GET /orgs/{org}/teams` | [x] |

### §action — `ActionApiWrapper`

| 方法 | HTTP | 勾 |
|------|------|------|
| `listWorkflows()` | `GET /repos/{owner}/{repo}/actions/workflows` | [x] |
| `listWorkflowRuns(workflowId)` | `GET /repos/{owner}/{repo}/actions/workflows/{id}/runs` | [x] |
| `listArtifacts(runId)` | `GET /repos/{owner}/{repo}/actions/runs/{id}/artifacts` | [x] |
| `listJobs(runId)` | `GET /repos/{owner}/{repo}/actions/runs/{id}/jobs` | [x] |

---

## 四、如何续接一个新端点

例：在 `RepositoryApiWrapper` 加 `listIssues(state)` 端点。

1. 打开 `RepositoryApiWrapper.java`，删掉对应的 `throw notImpl(...)` 方法
2. 写新方法体——按 v0 切片的方式调 `client.getJsonArray(path)`，再循环把 `JsonObject` 转 POJO（必要时先在 `model/` 包加字段）
3. 若响应里有新的领域字段，先扩 `model/Repository.java`（或加新 POJO），再 `fromJson` 反序列化
4. 给方法加个 `@Test` 用例——优先用 `MockGithubServer`（JDK HttpServer 包装，零新依赖）起本地 fixture，**不要真打 GitHub**
5. `mvn -f z-util-devops/z-util-devops-git/pom.xml test -o` 闸
6. 在本表状态列把 `[ ]` 改成 `[x]`
7. **本表变更与代码改动合并到一次 commit**（commit message 写明本批收口的 §wrapper 名字 + 方法列表）

---

## 五、测试基建：`MockGithubServer`

`src/test/java/com/zifang/util/devops/git/github/test/MockGithubServer.java`
- 基于 JDK `com.sun.net.httpserver.HttpServer`（无新依赖）
- 构造：`(method, path, responseBody, statusCode)` 起一条 route；调用 `newClient()` 返回已配 `http://localhost:port` 的 `GithubHttpClient`
- 关闭：try-with-resources；`close()` 注销 context + 停 server

示例：
```java
try (MockGithubServer mock = MockGithubServer.respondTo(
        "GET", "/repos/octocat/Hello-World",
        "{\"full_name\":\"octocat/Hello-World\", ...}", 200)) {
    Repository r = new RepositoryApiWrapper(mock.newClient(), "octocat", "Hello-World").get();
}
```

---

## 六、未来可能升级的非功能项

- 分页：GitHub 默认 30/页，最大 100。`GithubHttpClient` 现 v0 **不做自动翻页**，单页结果够大多数场景；要全量时 caller 自己循环 `?page=N`
- 速率限制：`X-RateLimit-Remaining` 头未拦截。生产场景需要：(1) 监控 + 自定义异常 / (2) 429 时按 `Retry-After` 退避
- Enterprise 端点：`config.getApiUrl()` 已经支持，但各 wrapper 内的路径拼接硬编码 `/repos/...` —— 切 Enterprise 时若路径不同需另写
- Webhook 验签 / 推送事件接收：v0 不做

---

## 七、与 z-util-devops-git 其它面的关系

- 复用 `z-util-parser-json` 的 `JsonObject` / `JsonArray`，不引新 JSON 库
- 底层用 JDK `HttpClient`（与 `z-util-http-core` / `z-util-devops-nexus` 同一套，零第三方 HTTP 依赖、零版本分叉）
- 与 `git/operations/GitClient`（jgit 层）**职责分明**：jgit 管本地仓库 + 协议层 Git 操作；`github/` 包管 GitHub 平台 REST
