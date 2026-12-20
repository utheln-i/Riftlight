# Riftlight

适用于 Minecraft 1.21.1 和 NeoForge 21.1.259 的维度探索模组。

在旅途中偶遇一道裂隙，走进另一个维度，再趁「裂隙回响」消散前决定要不要留下。

## 维度裂隙

| 类型 | 落点 | 引力 |
| --- | --- | --- |
| 蓝白色普通裂隙 | 目标维度的对应坐标附近 | 无 |
| 紫白色随机裂隙 | 对应坐标周围 2000 × 2000 格范围内的安全位置 | 无 |
| 蓝色黑洞 | 目标维度的对应坐标附近 | 有 |
| 紫色随机黑洞 | 与随机裂隙相同 | 有 |

每道裂隙持续 3 分钟，目标维度在生成时确定。通过同一道随机裂隙的玩家和其他实体共享落点。玩家穿越后会获得持续 5 分钟的「裂隙回响」。效果自然结束时，玩家会回到原维度入口附近。喝牛奶、死亡或再次跨维度都会取消这次回返。

黑洞苦力怕爆炸时会留下黑洞。被爆炸直接传送的玩家获得 3 分钟的「裂隙回响」。收集苦力怕掉落的碎片，可以制作投掷用的瓶装裂隙和黑洞，或用裂隙阻止器保护周围 32 × 32 × 32 格的区域。

## 配置

在 `config/riftlight-common.toml` 中，`[spawning]` 控制自然生成，`[destinations]` 控制传送目的地。两处都支持用 `mode` 和 `dimensions` 分别设置黑名单或白名单。默认允许已启用的维度，传送会排除当前维度。

## 构建

使用 JDK 21 和仓库自带的 Gradle Wrapper。首次构建需要联网下载依赖。

| 操作 | Windows PowerShell | Linux / macOS |
| --- | --- | --- |
| 构建模组 | `.\gradlew.bat build` | `./gradlew build` |
| 启动客户端 | `.\gradlew.bat runClient` | `./gradlew runClient` |
| 启动服务端 | `.\gradlew.bat runServer` | `./gradlew runServer` |

构建产物位于 `build/libs/`。将模组 JAR 安装到客户端和服务端的 `mods/` 目录。

## 许可

Riftlight 保留所有权利。NeoForged 工程模板的许可见 [TEMPLATE_LICENSE.txt](TEMPLATE_LICENSE.txt)。
