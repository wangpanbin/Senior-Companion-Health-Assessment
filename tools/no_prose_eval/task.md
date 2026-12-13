# 任务：给家属订单列表补日期区间筛选

## 背景

家属端「我的订单」页（`frontend/src/views/family/order-list.vue`）现在只有状态 tab。
后端 `GET /api/order` 的查询入参 `OrderQuery` **已经支持** `startDate` / `endDate`
（`yyyy-MM-dd`，含端点，见 `backend/src/main/java/org/company/nianglin/dto/OrderQuery.java`
与 `OrderServiceImpl#applyDateRange`），但前端没有把这两个参数接出去。

## 要求

1. 在列表页加一个**日期区间筛选**，能选起始日和结束日，并把它们作为 `startDate` / `endDate`
   传给 `GET /api/order`；格式必须是 `yyyy-MM-dd`（后端按这个格式解析，传别的会 400）。
2. 改筛选条件后必须回到**第 1 页**再请求，不能停在原来的页码。
3. 提供**清除**日期的方式，清除后恢复「不限日期」。
4. 不新增依赖，不改后端，不改 `docs/api/`，不顺手重构无关代码。
5. 保持现有状态 tab 的行为不变（tab 与日期可以同时生效）。

## 约束

- 接口调用继续走 `@/api`，不要在页面里直接 `import request` 或 `axios`。
- 样式沿用现有令牌（`--nl-*`），不要写死颜色 / 圆角。
- 表单/筛选控件的错误或空值不要用 `ElMessage` 一闪而过的方式处理。

## 交付

- 可用编辑器打开的改动（工作区即交付物），不需要提交。
- 如果写了测试，放在 `frontend/src/**/__tests__/` 下。