# 完整版 AR 在 labPBR 下的接管验证

沿用[上一轮环境和计时边界](../README.md)。NeoForge 1.21.1、AK-47 和 ACOG TA31，1024 × 640。两次独立启动使用同一份探针源码，分别只装完整版 AR 1.0.18-alpha 或 Lite 0.5.1-hud-beta，使用各自的默认配置。完整版 Iris 兼容与 polygon_processing 均为 ENABLED。两次均有光影包变量未识别警告，无 GL 错误。每组 9 张截图均检查开镜进度，未比较像素一致性。

| 稳定开镜，逐帧中位数 | 完整版 AR | Lite |
| --- | ---: | ---: |
| 纳入帧数 | 1244 | 1238 |
| 非空部件调用 | 51 | 51 |
| 满足 TaCZ 完整版 AR 接入条件 | 46 | 0 |
| Box / PerFace 的 compile 调用 | 36 | 755 |
| 首次结束批次前的模型 CPU 提交 | 59.4 μs | 502.65 μs |
| IrisCompat.endBatch | 34.9 μs | 135.4 μs |
| 全场景 Iris 贴图回调 | 3.0 μs | 3.4 μs |

部件探针在 TaCZ 的取消逻辑前检查非空部件及加速消费者，记录调用次数。最后三列新增计数依次为非空部件、满足 AR 条件、两种 Cube.compile 的实际调用。compile 指 CPU 生成顶点，不是编译 GLSL。计数范围为整帧 TaCZ。Lite 通过自己的路径判断光影，开启光影时退回原顶点消费者。两组均未在稳定期新建 PBR 材质组。AR 在该 CPU 区间外仍有缓冲提交和 GPU 计算，不能根据耗时比例推算 FPS、GPU 成本或画质。

使用 python benchmarks/pbr/fullcheck/analyze.py 复算。run.py 使用与上一级相同的本地依赖，每次传入新实例名和一个待测 JAR，数据写入 .compat/pbr/fullcheck。首次试跑的部件探针在取消之后执行，只看得到回退部件，已调整优先级并以新探针重跑两组。
