# 同装完整版 AR 与 Lite 时切换光影

测试版本为 Lite 0.5.1-coexist-beta、Accelerated Rendering 1.0.18-alpha 和 TaCZ 1.2.0-hotfix2。NeoForge 1.21.1 使用 Iris 1.8.12 和 Sodium 0.6.13。Forge 1.20.1 使用 Oculus 1.8.0 和 Embeddium 0.3.31。光影包为 Complementary Unbound r5.8.1，RP_MODE=3。

Lite 在资源加载时登记自己的普通渲染程序。AR 同装且 Lite 就绪时，仅在非光影渲染中将 TaCZ 的 ARCompat.shouldAccelerate() 结果限制为 false，避免 TaCZ 在枪身和瞄具处理前选择 AR 专用路径。不会改动 AR 的全局渲染开关。开启光影后，Lite 不进入光影部件捕获，原有 AR 选择原样保留。没有 AR 时仍可使用 Lite 的光影加速。未知光影状态不会强行接管。

## 实测

在虚空世界使用 AK-47 和 ACOG TA31，开启实验镜片。每次切换都在同一个客户端和世界中进行，每段稳定采样 35 个 tick。下表中的数对依次是 AR 的 TaCZ 部件提交次数和 Lite 的间接绘制次数。二者单位不同，仅用于确认接管方。探针在 AR 的 AcceleratedBufferBuilder.doRender 入口只计数 BedrockPart，同时读取 Lite 的最终间接绘制、光影批量写入、Transform Feedback 绘制和镜片裁切计数。

| 实例 | 第 1 段 | 第 2 段 | 第 3 段 |
| --- | --- | --- | --- |
| [NeoForge 关→开→关](nco1.txt) | 0 / 208 | 9108 / 0 | 0 / 209 |
| [NeoForge 开→关→开](nco2.txt) | 5520 / 0 | 0 / 209 | 9568 / 0 |
| [Forge 关→开→关](fco1.txt) | 0 / 458 | 12195 / 0 | 0 / 655 |
| [Forge 开→关→开](fco2.txt) | 8505 / 0 | 0 / 510 | 14580 / 0 |
| [NeoForge 无光影加载器](nco3.txt) | 0 / 210 | — | — |
| [Forge 无光影加载器](fco3.txt) | 0 / 459 | — | — |
| [NeoForge 无加载器且手动禁用 Lite](nco4.txt) | 9614 / 0 | — | — |

所有采样段瞄准进度均为 1.0，读取 GL 错误均为 0。同装实例的 Lite 光影批量写入和反馈绘制计数均为 0。启用光影时 Lite 未裁切镜片颜色，关闭光影后恢复裁切。这里只检查渲染归属，不能按计数比较性能。

独立安装 Lite 的回归使用[反馈顶点探针](../feedback/README.md)。[NeoForge](neo-alone.txt) 和 [Forge](forge-alone.txt) 分别回读 152,912 和 117,540 个顶点，位置误差为 0，法线和切线最大量化差异为 1，均未发生切线方向翻转。

Forge 直接以光影开启状态进入世界时，Oculus 的 copyPreTranslucentDepth 在初始化阶段报告一次 GL 1282。该次同装和单装的路由或几何检查通过，严格 GL 脚本仍返回失败。此前[移除 Lite 的对照](../geometry/forge/stock.txt)也能复现。先关闭光影进入世界再开启的本轮同装实例未出现此错误。

## 复跑

脚本依赖本机 .compat 离线实例、Java 类路径和 Forge 重映射缓存。每次使用新的实例名。默认执行关→开→关，可加 `--reverse` 反向测试，或用 `--no-loader` 移除光影加载器和性能模组。另加 `--disabled` 验证 Lite 被显式禁用时的行为。这些参数只用于测试。

- NeoForge 使用 `python benchmarks/pbr/coexist/run.py 实例名 Lite的JAR路径`。
- Forge 使用 `python benchmarks/pbr/coexist/forge/run.py 实例名 Lite的JAR路径`。

完整本地日志和三个阶段的截图位于 .compat/pbr/coexist 和 .compat/pbr/forgecoexist 的对应实例目录。这里保留模组哈希值、切换事件和采样结果。
