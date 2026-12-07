# 留白 · 第三方许可清单

版本 v1.0 · 2026-12-07

留白自身是 AGPL-3.0。下面是进到仓库或打进 APK 的第三方代码，加依赖时同步这里。

## 界面组件库

| 名字 | 坐标 | 版本 | 许可 |
|---|---|---|---|
| mochi | `ui.feice:mochi-compose` 等 | 0.3.0 | 见其仓库 |
| cupertino | `io.github.robinpcrd:cupertino` | 3.3.1 | 见其仓库 |
| miuix | `top.yukonga.miuix:miuix-ui` | 0.9.4 | 见其仓库 |

## 搜索（0.2.0 新增）

| 名字 | 来源 | 版本 | 许可 | 备注 |
|---|---|---|---|---|
| sqlite-android（requery 的 fork，编了 FTS5） | `com.github.rikkahub:sqlite-android`（JitPack） | `80cedc8888`（锁 commit） | Apache-2.0 | 打进 APK 的是 `libsqlite3x.so` |
| simple 分词器 | wangfenjin/simple，编译产物取自 rikkahub 仓库 `app/src/main/jniLibs/arm64-v8a/libsimple.so` | 随 rikkahub 那一份（7,591,064 字节） | MIT / GPLv3 双许可 | 预编译二进制，仓库内原样存放，未改动 |

**照抄的代码**：本地搜索的做法（索引表结构、增量维护、查询表达式拼接、落单代理字符处理、SQLite 扩展注册）
整体照抄自 [rikkahub](https://github.com/rikkahub/rikkahub)，该仓库是 AGPL-3.0，与留白同许可。
抄过来的文件在源码里都注明了出处：`data/NoteFts.kt`、`data/FtsQuery.kt`、`data/Surrogates.kt`、`data/SQLiteConfiguration.kt`。
