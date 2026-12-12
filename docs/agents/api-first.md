# 8 · 接口先行（这是本项目的开发模式）

> 本文件是 `AGENTS.md` **§8** 的落地位置；小节编号与拆分前一致。

---

> **约定**：后端先按 `docs/api/` 出接口与 Mock 数据；前端用 Mock 开发，不等后端写完。
> 接口一旦变更，必须在群内提前通知前端，并**同步更新 `docs/api/` 与 Knife4j 注解**。

AI 在任何"新增 / 修改 / 删除接口"的场景下，必须：

1. 先改 `docs/api/<n>-<module>.md`（路径、方法、权限、请求体、响应、错误码、字段说明、示例）。
2. 再改后端 Controller / Service / DTO / VO，并补 `@Operation` / `@Tag` / `@Schema` 注解（Knife4j 自动生成）。
3. 再改前端 `frontend/src/api/<module>.js` 与对应页面，**不要**让前端先发现接口变了。
4. 若新增错误码：先更新 `ResultCode` 枚举，再更新 `docs/api/README.md` 错误码总表，**两处必须保持一致**。
