# TaCZ 光影与 PBR 路径检查

**优先测枪身模型提交，保留光影加载器的顶点消费者。** 两次独立启动中，贴图查询稳定命中，空批次开销较小。这里记录的是改动前的基线。后续实现见[CPU 顶点批量提交](geometry/README.md)和[GPU 变换及完整版 AR 对照](feedback/README.md)。

## 条件

Windows、RTX 4070 Laptop、驱动 621.14、GL 4.6、NeoForge 21.1.219、Minecraft 1.21.1、TaCZ 1.2.0-hotfix2、Lite 0.5.1-hud-beta、Iris 1.8.12、Sodium 0.6.13、Complementary Unbound r5.8.1，光影包 RP_MODE=3。未安装 BCn 或 Mesh Loader。第一人称 AK-47 配 ACOG TA31，实验镜片开启，1024 × 640，限帧 120，隐藏窗口，虚空标靶，无 HUD。每次检查三视角共九帧，瞄准进度 1.0，GL 错误为零，Lite 间接绘制增量为零。Iris 报告光影包的 BIOME_PALE_GARDEN、endFlashIntensity 未识别。Iris 的 TextureFormatLoader.getFormat() 为 null，未覆盖资源包显式声明纹理格式后的参数设置开销。

## 结果

取客户端 tick 140 到 364，含三次视角切换。下表为每帧各区间累计 CPU 墙钟时间的中位数，单位微秒。几个区间可嵌套，不能相加。探针时间包含计数、Java 调用、可能的驱动等待。未测 GPU 片元耗时、整帧增益，也没有在 Forge 或手机上重复此测量。

| 运行 | 帧数 | BedrockModel 进入到第一次结束批次前 | IrisCompat.endBatch | 全场景 Iris.onSetShaderTexture | 新加载材质组 |
| --- | ---: | ---: | ---: | ---: | ---: |
| lab | 1205 | 577.7 | 171.5 | 4.3 | 0 |
| lab2 | 1243 | 508.7 | 138.4 | 3.4 | 0 |

- **模型提交**。独立的 trace 跟踪中，从 tick 150 的标记帧之后，枪身每次中位 552.5 微秒，配件每次 2.0 微秒。只覆盖各自 BedrockModel 内首次结束批次前的区间，包含取缓冲、骨骼遍历、顶点变换和消费者写入，不含后续目镜、回调和镜片合成。下一步适合在 BedrockCubeBox 和 BedrockCubePerFace 对标准方块复用同一姿态下的角点位置变换，逐面保留 UV、法线、顶点顺序和光影加载器生成切线的过程。需验证实际重复角点比例、JIT 分配消除、镜像、退化面和逐顶点等价性，未证明该改动一定有收益。
- **批次**。lab2 开镜时每帧 11 次 TaCZ 兼容调用，进入 Iris 全量 endBatch 10 次，其 drawCalls 计数增加 9。3 次未增加计数，合计中位约 7.2 微秒。该计数代表 Iris 绘制段。模板写入、反转、准星和手部状态切换依赖提交顺序，不能单凭零绘制段删掉调用。
- **贴图**。两轮开镜每帧中位 33 次全场景回调、20 次材质组查询。lab2 首次创建 AK 和 ACOG 材质组分别耗时 1.56 和 2.18 毫秒，各只有一次，不能外推切枪卡顿。Iris 和 Oculus 的 PBRTextureManager 已按底图 ID 管理材质组，删除纹理或重载时会失效。Lite 不宜再做一层绑定缓存。
- **容易误判的回调**。trace 在 tick 100 和 150 分别核对底图和材质组，AK、ACOG 的法线和高光 ID 均区别于默认占位图。开镜标记帧中 4 次 ACOG 和 1 次 AK 查询匹配对应材质组。最后一次 ACOG 回调来自 ScopeLensRenderer，没有发生材质查询，此时管线的当前 ID 不能作为绑定判据。此检查验证管线选择，未读回 GPU 纹理内容。

## 复算与复跑

运行 python benchmarks/pbr/analyze.py 可从本目录三份日志摘录复算。lab2 为带绘制段计数的主探针。lab 和 trace 的差异以同名前缀补丁保存，在副本中从 lab2 分别应用。trace 包含额外日志和两次调用栈采样，只用于定位。lab 的 COLD 字段按帧累加，lab2 和 trace 记录单次耗时。PBR 行依次为 tick、模型次数、兼容调用次数、全场景贴图回调次数、查询次数、加载次数、前三段计时与加载耗时（纳秒）、最后观察到的两对纹理 ID、枪和镜底图回调次数。lab2 和 trace 追加 Iris 批次、绘制段、空批次和空批次耗时。

run.py 复用本机独立测试环境，需要 Windows、JDK 21、已有的 NeoForge 类路径、游戏启动文件和本地光影包。传入新运行名与 NeoForge Lite JAR 路径，在 .compat/pbr/repro 下启动独立实例。未打包游戏或光影包。首次尝试使用旧实例时未装入 Iris，已排除。上述三份日志均来自重新建立的独立实例。
