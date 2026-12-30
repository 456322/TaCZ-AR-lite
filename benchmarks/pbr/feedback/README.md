# 0.5.1-feedback-beta 第一人称枪身光影测试

## 实现

采用完整版 AR 默认路径中局部网格、姿态和绘制分离的做法。保留 Lite 的 OpenGL 4.0 要求。当前只在第一人称枪身的独立根节点上执行，其他部分保留[之前的光影顶点路径](../geometry/README.md)。

1. TaCZ 决定动画、可见部件和材质。Lite 捕获实际提交的方块面、姿态、光照、覆盖层和 Iris 或 Oculus 的三个材质 ID。仅在 TaCZ 使用光影手部包装器、原手部缓冲无待提交数据且没有额外 RenderType 包装时尝试接管。
2. 连续两次部件对象和顺序相同后上传局部几何。只保存一份当前布局，每面 84 字节。布局变化当次回到 CPU 路径。超过 128 个非空部件或 16,384 个面，或者少于 256 个面，使用 CPU 路径。阈值是控制空间和启动成本的工程选择，未测出所有设备的最优分界点。
3. 复用原有四个轮换的姿态 UBO，每个部件只写 80 字节。GLSL 400 顶点阶段每次处理一个四边形，按变换后的对角线和 UV 计算法线与切线。Transform Feedback 将四个带扩展属性的顶点写回 GPU 缓冲。输出每顶点 56 字节，NeoForge 在结尾多两个填充字节，属性偏移保持不变。测试中的 2,012 个面和 27 个部件每次仅上传 2,160 字节姿态，之前需要从 CPU 写出 434,592 字节实体顶点。GPU 仍需写入和读取变换结果。
4. 复用顺序四边形索引，通过 Minecraft 的 VertexBuffer.drawWithShader 使用当前光影实体着色器，最终执行 glDrawElementsBaseVertex。局部 VBO 独立，baseVertex 为 0。没有改写光影包、增加计算着色器或引入 MDI。生产代码不回读 GPU 顶点。无光影的原间接绘制独立保留。

只有符合条件的枪身在原批次结束前直接绘制，Iris 的段计数不再包含这次绘制。Iris 1.8.12 的 mergeRendering 只用于防止 RenderType.draw 重复设置和清理状态，此处显式执行一次 setup 和 clear，不修改这个全局开关。已有其他手部几何、光影格式不匹配或驱动不支持时沿用 CPU 路径。这个实现假定标准 TaCZ 方块烘焙后的局部坐标固定，姿态通过矩阵变化。直接改写角点对象、在遍历中自行结束手部批次或改写标准绘制内部逻辑的第三方模组仍有兼容风险。

## NeoForge 实机对照

Windows，RTX 4070 Laptop，驱动 621.14，Minecraft 1.21.1，NeoForge 21.1.219，TaCZ 1.2.0-hotfix2，Iris 1.8.12，Sodium 0.6.13，Complementary Unbound r5.8.1，RP_MODE=3。AK-47 配 ACOG TA31，实验镜片开启，虚空世界，隐藏窗口，无 HUD，1024 × 640，限帧 120。每次启动检查三个视角共九帧，瞄准进度均为 1。每个实例只装一个待测模组。完整版 AR 1.0.18-alpha 使用默认 BASEVERTEX，Iris polygon_processing 开启。

每帧累计三次 BedrockModel.render 调用，统计 tick 140～364。由于新路径在第一次 IrisCompat.endBatch 之前已经绘制枪身，主要比较从进入模型到该调用返回的 CPU 墙钟时间。表中另列出调用前的中位数方便对照。单位为微秒。包含驱动等待，未涵盖后续粒子、手臂、镜片合成及 AR 可能延后执行的提交。

| 顺序 | 帧数 | 结束批次前中位数 | 含首次结束批次中位数 | 含首次结束批次 P95 |
| --- | ---: | ---: | ---: | ---: |
| [AR A](arA.txt) | 1,200 | 73.65 | 79.55 | 123.52 |
| [Lite CPU A](cpuA.txt) | 1,220 | 285.30 | 333.75 | 548.65 |
| [Lite GPU A](gpuA.txt) | 1,232 | 169.95 | 177.55 | 300.25 |
| [Lite GPU B](gpuB.txt) | 1,234 | 158.10 | 166.30 | 269.27 |
| [Lite CPU B](cpuB.txt) | 1,242 | 267.10 | 305.60 | 422.18 |
| [AR B](arB.txt) | 1,239 | 58.90 | 64.90 | 104.44 |

相对 0.5.1-pbr-beta，含首次结束批次的 CPU 中位数分别减少 156.2 和 139.3 微秒，下降 46.8% 和 45.6%。新版在这个区间仍需完整版 AR 的 2.23 和 2.56 倍时间。两次新版计时运行各执行 1,943 次反馈绘制，只上传一次静态布局。

另起两个实例，只对枪身在上述起止点插入 GPU 时间戳并延迟读取。记录到的区间中位数由[旧版 46.08 微秒](stampOld.txt)增至[新版 76.80 微秒](stampNew.txt)，额外约 30.72 微秒。时间戳间隔可以包含等待 CPU 提交的空闲时间。两种时钟和测量范围不同，不能用 CPU 节省值直接减去该差值。这里只覆盖一种显卡和光影组合，未测整帧 FPS，也无法推断移动端和 GPU 满载时的收益。

## 正确性与已知问题

探针在非计时运行中回读反馈 VBO，用同一姿态和光照重新经原版逐方块消费者生成参考顶点。忽略填充字节，逐顶点核对数值。两端各 65 项单元测试通过。

| 运行 | 对照次数 | 顶点数 | 最大位置误差 | 法线和切线分量最大量化差 | 切线方向翻转 | 其他字段差异 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| [NeoForge](neo4.txt) | 18 | 144,864 | 0 | 1 | 0 | 0 |
| [Forge](forge4.txt) | 17 | 133,212 | 0 | 1 | 0 | 0 |

[另一次 NeoForge 测试](cap40.txt)限制 LWJGL 到 OpenGL 4.0 核心接口，反馈绘制命中 1,915 次，核对 144,864 个顶点，误差与上表一致。相同限制下[关闭光影](plain.txt)，原索引间接绘制成功，九次镜片回放的 RGBA 一致。驱动仍是支持 4.6 的 RTX 4070 Laptop，未在原生 4.0 设备、Mac 或手机上实测。

Forge 1.20.1 使用 Forge 47.4.32、Oculus 1.8.0 和 Embeddium 0.3.31。启动时 Oculus 的 copyPreTranslucentDepth 报 GL_INVALID_OPERATION 1282，源和目标内部格式不兼容。[上轮卸载 Lite 的实例](../geometry/forge/stock.txt)出现相同错误。开镜阶段 err=0，顶点验证通过，但脚本保留严格 GL 检查，整体退出码为 1。没有测 Forge 加速幅度。顶点对照也不能证明所有光影逐像素相同。

## 复算

执行 `python benchmarks/pbr/feedback/analyze.py` 读取保存的逐帧数据。FRAME 四列为 tick、模型调用数、第一次结束批次前累计纳秒、含第一次结束批次累计纳秒。INTERVAL 两列为 tick 和时间戳间隔纳秒。文件包含测试 JAR 指纹和场景检查结果。

本机复跑依赖已有的 .compat 离线实例、游戏资源、Java 类路径和 Forge 重映射缓存。每次选用新实例名。测试参数由探针处理，玩家无需设置。

- `python benchmarks/pbr/feedback/run.py 实例名 JAR路径 --timing` 执行 CPU 计时，另加 `--timer` 测枪身时间戳。
- `python benchmarks/pbr/feedback/run.py 实例名 新版JAR路径` 执行 NeoForge 顶点验证。另加 `--gl40` 限制 LWJGL 的核心接口版本。
- `python benchmarks/pbr/feedback/forge/run.py 实例名 新版JAR路径` 执行 Forge 顶点验证。仅调试探针使用 GL 4.3 同步调试回调。
- `python benchmarks/pbr/feedback/analyze.py --export` 从本机实例导出精简记录并复算，使用脚本中对应的实例名。
