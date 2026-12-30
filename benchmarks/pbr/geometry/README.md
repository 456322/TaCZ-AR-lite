# 光影下的 TaCZ 顶点批量提交

0.5.1-pbr-beta 沿用原来的光影批次，保留 Iris 和 Oculus 对 PBR 贴图的选择与绑定。前期[基线](../README.md)显示，开镜时大部分可节省的 CPU 时间花在模型提交上。此次改动集中在这个区间。

## 实现和限制

- 只处理标准 BedrockCubeBox 和 BedrockCubePerFace。按部件保存角点引用、面索引、UV 和面中心 UV，继续过滤原先会跳过的重复顶点退化面。每个立方体最多变换八个独立角点。每次提交都检查方块对象及顺序，按当前姿态重新计算位置、法线和切线。假设 TaCZ 烘焙后不在原对象上替换面、UV 或顶点引用。
- 沿用渲染线程和加载器的实体顶点格式。实体、方块实体、物品 ID 取自当前渲染状态。按加载器的精度处理法线，切线使用其 NormalHelper。直接写入 Sodium 或 Embeddium 的批量接口，保留原来的绘制顺序。共享一块 2,048 顶点的暂存区，NeoForge 108 KiB，Forge 112 KiB。分块不拆立方体。没有新增 GPU 计算或 GL 状态查询。
- 仅在光影世界阶段、四边形边界和已识别的消费者上生效。单部件超过 2,048 个立方体、未知格式、接口缺失、额外包装或非白色顶点均回退。原来的无光影间接绘制保持独立。没有尝试接管阴影、光影包的片元着色或 Mesh Loader 的自定义网格。其他模组若直接修改标准 Cube.compile 内部行为，批量命中时可能跳过该修改。

## NeoForge 计时

Windows，RTX 4070 Laptop，驱动 621.14，OpenGL 4.6，Minecraft 1.21.1，NeoForge 21.1.219，TaCZ 1.2.0-hotfix2，Iris 1.8.12，Sodium 0.6.13，Complementary Unbound r5.8.1，RP_MODE=3。虚空世界，隐藏窗口，1024 × 640，120 帧上限，无 HUD，AK-47 配 ACOG TA31，实验镜片打开。每次启动检查三个视角共九帧，均达到开镜进度 1.0。测试包和基线只装一个。没有安装完整版 AR、BCn 或 Mesh Loader。

按旧、新、新、旧的顺序独立启动。计时模式仅在 BedrockModel.render 入口和第一次调用 IrisCompat.endBatch 前打点，避开每方块计数、额外回放和逐字节比较。每帧累加三次调用，取 tick 140 到 364。区间包括获取缓冲区、部件遍历、变换和写入。每个原始文件包含对应 JAR 的 SHA-256、场景检查和未筛选的逐帧计时。

| 运行 | 测试包 | 帧数 | CPU 中位数 | CPU P95 |
| --- | --- | ---: | ---: | ---: |
| [A1](timeOld.txt) | hud-beta | 1,233 | 546.9 μs | 752.3 μs |
| [B1](timeNew.txt) | pbr-beta | 1,235 | 404.2 μs | 582.3 μs |
| [B2](timeNew2.txt) | pbr-beta | 1,240 | 266.5 μs | 354.9 μs |
| [A2](timeOld2.txt) | hud-beta | 1,236 | 536.8 μs | 754.0 μs |

两组模型提交中位数分别下降 26.1% 和 50.4%。新包两次运行的耗时差异较大，未隔离 JIT 编译和机器频率变化。不能据此推算整帧 FPS、GPU 时间、手机性能或其他枪包收益。之前[完整版 AR 的测量](../fullcheck/README.md)使用另一组探针，其同区间 CPU 耗时更低。这次测试比较的是 Lite 的两个版本。

## 顶点验证和已知问题

- [NeoForge](verify.txt) 另起实例，使用同一部件、姿态、光照及覆盖层，把原逐方块输出与批量输出写到独立缓冲。比较 416 次，共 139,488 个顶点。含 312 次在批量写入前后插入标量输出，其中 156 次使用 TaCZ 的 UnshadedVertexConsumer。54 字节步长，跳过偏移 35 的填充，其他字节差异为 0。关闭光影后另做九次镜片回放，RGBA 相同。
- [Forge](forge/audit.txt) 在 Minecraft 1.20.1、Forge 47.4.32、Oculus 1.8.0、Embeddium 0.3.31、同一光影包和武器组合下进行混合写入对照。225 次共 78,192 个顶点，56 字节步长，跳过偏移 35、54、55 的填充，其他字节差异为 0。未测 Forge 性能。上述验证使用 Lite 原有退化面过滤，覆盖的是输入顶点有效字段，无法证明所有光影画面逐像素相同。
- **Forge 严格 GL 检查未通过。** 进入世界时发生一次 GL_INVALID_OPERATION 1282，源与目标内部格式不兼容。同步调试回调定位到 Oculus 的 RenderTargets.copyPreTranslucentDepth 调用 Gl43CopyImage.copy。[卸载 Lite 的对照](forge/stock.txt)也出现相同调用栈。之后开镜没有再读到 GL 错误。探针保留失败退出码，没有屏蔽启动错误或修改 Oculus。

## 复算和本机复跑

执行 `python benchmarks/pbr/geometry/analyze.py` 可以独立复算上表。实机脚本使用本机的离线游戏目录、资源、映射和 Java 类路径，需按各自环境调整。为避免混入历史记录，每次使用新实例名。测试探针的参数和 GL 调试回调仅用于测量，玩家安装模组无需参数。

- NeoForge 使用 `python benchmarks/pbr/geometry/run.py 实例名 JAR路径 --timing`。去掉 `--timing` 可对新包执行顶点比较。输出目录为 `.compat/pbr/geom`。
- Forge 使用 `python benchmarks/pbr/geometry/forge/run.py 实例名 JAR路径`。将 JAR 路径换成 `stock` 可卸载 Lite 对照。输出目录为 `.compat/pbr/forgeads`。GL 调试探针所在机器支持 OpenGL 4.3 调试接口。
