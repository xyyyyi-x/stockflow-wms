# Backend

RuoYi-WMS 后端源码快照，对应冻结版本：

- HEAD：`43f98b4db68d7707e612a0a2b037bb1e2ceb65b4`
- 验收标签：`s1-core-accepted-43f98b4`
- 上游基础：`7892bae5ff731fb15b4935fdc75d5501bb3abbd3`

本目录保留后端 Java 源码与 Maven 模块，不包含上游推广 README、公众号图片或官方前端。数据库脚本统一放在仓库根目录 `sql/`。

构建：

```bash
cd backend
mvn -DskipTests clean package
```

运行与环境变量说明见仓库根目录 `README.md`。许可证与二次开发归属见根目录 `LICENSE`、`NOTICE.md`。
