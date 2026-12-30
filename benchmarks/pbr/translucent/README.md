# 无光影半透明枪身测试

## 场景和口径

Windows 10、Ryzen 7 8845HS、RTX 4070 Laptop、NVIDIA 621.14、Java 21.0.8。NeoForge 1.21.1、TaCZ 1.2.0-hotfix2、AR 1.0.18-alpha、Iris 1.8.12、Sodium 0.6.13，1024 × 640，帧率上限 120。对比同装 AR 后关闭光影的两个本地版本。旧版为 0.5.1-coexist-beta，其半透明枪身由 TaCZ 提交。新版为 0.5.1-translucent-beta。

探针在独立客户端的虚空世界中手持 AK-47，使用 ACOG TA31 完全开镜，前方有彩色条纹。第一段为普通裁切，第二段开启透明材质，把枪身纹理中 12,471 个非零 alpha 像素在显存中改为 128，保留透明孔洞。原版枪包和硬盘贴图保持不变。每段从第 25 tick 到第 52 tick 采样，排除首帧烘焙。三个旧版实例和三个新版实例均独立启动。

探针测量渲染线程从枪身 BedrockModel.render 入口到第一次 RenderHelper.endBatch 返回的墙钟时间，包含驱动提交的等待，不含后续配件、粒子、完整镜片处理和整帧其余工作。采样不插入逐 cube 钩子，不强制等待 GPU。表中单位为微秒，按各组原始样本合并计算，中位数按偶数样本中间两项平均，P95 取最近秩。客户端日志仅为快速查看，偶数样本取偏上中位数。

| 材质 | 版本 | 样本 | 各轮中位数 | 合并中位数 | P95 |
| --- | --- | ---: | --- | ---: | ---: |
| 半透明 | 旧版 | 486 | 465.60 / 485.25 / 471.55 | 475.60 | 636.7 |
| 半透明 | 新版 | 484 | 206.30 / 203.40 / 210.30 | 207.75 | 293.0 |
| 裁切 | 旧版 | 483 | 221.25 / 190.00 / 188.30 | 195.50 | 310.0 |
| 裁切 | 新版 | 484 | 186.90 / 196.50 / 197.30 | 192.70 | 250.0 |

半透明枪身提交中位数降低 56.32%。裁切组的中位数变化小于轮次波动。以上仅描述本机这个场景的 CPU 耗时，无法据此推算整帧 FPS、GPU 时间或其他设备的收益。旧版半透明阶段 Lite 提交为零，新版 484 次枪身调用对应 484 次 Lite 间接绘制。采样后的光影检查另外开启 Complementary Unbound r5.8.1，验证默认由 AR 提交、临时关闭 AR 强制半透明加速后由 TaCZ 回退、恢复设置后再次由 AR 提交。三个光影阶段 Lite 均不提交枪身。

## 排序和画面

仅对标准 Bedrock 枪身及配件的已知透明材质生效，保留原始 RenderType、模板及双面状态，使用原版半透明片元程序。只将当前模型中会交给同一次 endBatch 的根节点合并。对重复骨骼分配独立姿态槽，按可见部件顺序生成四边形列表。局部中心取顶点 0 和 2 的中点，按当前骨骼姿态变换后，根据原版距离平方或正交负 Z 做稳定基数排序。排序和索引生成在 CPU 上完成，GPU 复用静态顶点，更新姿态和索引。遇到自定义排序、非白色 RGB、非标准缓冲或超预算时回退。Mesh Loader 的透明通道、瞄具专用模板绘制和光影路径仍由原流程处理。

[旧版截图](results/transBase1.png) · [新版截图](results/transFinal1.png) · [绝对差值放大四倍](results/diff4x.png)

首轮逐像素对比，655,360 个像素中有 3,478 个存在 RGB 差异，其中 321 个的最大通道差超过 16。三轮全图 RGB 通道平均绝对差依次为 0.0309、0.0050、0.0141，范围 0 到 255。截图来自独立启动，未锁定动画子帧。先求中心再变换与先变换顶点再取中点也可能有浮点差异，不能保证逐像素一致。相交透明面仍受原版面中心排序的限制。

## 双端回归

[Forge 1.20.1 旧版](results/forgeAlphaBase.txt)和[新版](results/forgeAlphaFinal.txt)均使用 Oculus 1.8.0、Embeddium 0.3.31 和同版本 AR、TaCZ。关光影、开光影、再关光影三个阶段，旧版 Lite 的提交数为 0 / 0 / 0，新版为 575 / 0 / 405。新版中间阶段由 AR 提交 10,395 个部件，三段 GL 错误均为 0。取样次数受帧率影响，只核验路径，不用来比较性能。[Forge 枪身与镜片局部对比](results/forge.png)依次为旧版、新版和放大四倍的差值。

[NeoForge 独立运行记录](results/gl40Preview.txt)移除 AR、Iris、Sodium，在 LWJGL 限制 OpenGL 4.0 接口后确认 OpenGL40 为真、OpenGL41 为假。测试探针将第一人称枪身顶点 alpha 临时设为 0.5，162 次调用均由 Lite 提交。随后加入非白色顶点着色，162 次调用全部回退，取消着色后 161 次调用全部恢复。日志中的 inputAlpha 为探针修改前的参数，OVERRIDE 为实际覆盖值。[局部画面](results/preview.png)依次为半透明纹理、叠加顶点 alpha、额外着色回退、恢复。此项验证接口范围和回退，不代表已在原生 GL 4.0 老显卡、手机或 macOS 上实测。

## 复测

[原始纳秒序列和路由日志](results/) 可直接运行 `python benchmarks/pbr/translucent/analyze.py` 汇总。文件名末尾的 0 表示裁切，1 表示半透明。每个实例的 txt 记录使用的 JAR 哈希。

下列客户端命令依赖本地 .compat 离线实例、Gradle 缓存与 TaCZ 客户端类路径。每次需换用未占用的实例名。参数只供测试探针使用。

```powershell
python benchmarks/pbr/translucent/run.py old01 (Get-Item neoforge/build/libs/*-coexist-beta.jar) --baseline
python benchmarks/pbr/translucent/run.py new01 (Get-Item neoforge/build/libs/*-translucent-beta.jar)
python benchmarks/pbr/translucent/run.py limited01 (Get-Item neoforge/build/libs/*-translucent-beta.jar) --gl40
python benchmarks/pbr/coexist/forge/run.py forgeOld01 (Get-Item build/libs/*-coexist-beta.jar) --translucent --baseline
python benchmarks/pbr/coexist/forge/run.py forgeNew01 (Get-Item build/libs/*-translucent-beta.jar) --translucent
```
