# Thyme108 RAW

**一款面向 Xiaomi Mi 10S 的真 Bayer、108 MP RAW 相机——以 Kotlin、Jetpack Compose 和 Material 3 Expressive 原生构建。**

<p align="center">
  <img src="docs/media/banner.png" width="100%" alt="Thyme108 RAW — 深色编辑风格横幅，带相机光圈 RAW 标志、副标题“108MP True Bayer RAW Camera · Jetpack Compose M3E”以及传感器/格式标尺 12032×9024 · 10-bit CFA / Linear DNG · SOF3 Lossless · S5KHMX">
</p>

<p align="center">
  <a href="RELEASE_NOTES.md"><img src="https://img.shields.io/badge/version-v1.4.0--beta-E4573B?style=flat-square&amp;labelColor=151820" alt="版本 v1.4.0-beta"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-C7B27D?style=flat-square&amp;labelColor=151820" alt="许可证 GPL-3.0"></a>
  <img src="https://img.shields.io/badge/stack-Kotlin%20%2B%20Jetpack%20Compose%20M3E-8A90E8?style=flat-square&amp;labelColor=151820" alt="技术栈：Kotlin + Jetpack Compose M3E">
  <img src="https://img.shields.io/badge/device-Xiaomi%20thyme%20%2F%20S5KHMX-89A8A3?style=flat-square&amp;labelColor=151820" alt="设备：Xiaomi thyme / S5KHMX">
</p>

<p align="center"><a href="README.md">English</a> · <strong>简体中文</strong> · <a href="README.ja.md">日本語</a></p>

**Thyme108 RAW 是一款面向 Xiaomi Mi 10S（`thyme`，S5KHMX）的开源原生 Android 相机。** 它不把厂商处理后的 JPEG 当作唯一事实来源，而是将全分辨率 Bayer 传感器采样保留为真正的 DNG RAW，并在此基础上提供无损压缩、校准后的元数据与可选端侧计算输出。当前 **v1.4.0-beta / versionCode 23 Pre-release，Batch 1（已由 Batch 2 扩展并正式签名）** 在 v1.3 Simplex 颗粒、v1.2 mono108 Linear DNG 与 v1.1 滤镜/LUT/JPEG 烘焙之上，新增全部 **20** 支 spektrafilm 运行时胶片的只读 `THYMELUT` v1 紧凑二进制库、分类筛选与持久化内置收藏。Fotufilm 分支因已记录的 Windows 工具链门禁停止，**随包 FOTU LUT 为 0**，未混入示例或第三方 APK 资源。它专注单一设备，并非通用相机应用。

## 目录

- [为什么存在 Thyme108 RAW](#为什么存在-thyme108-raw)
- [红色光晕、布局修复与正式签名 v1.4.0-beta（Batch 2）](#红色光晕布局修复与正式签名-v140-beta-batch-2)
- [开放光谱 LUT 库与 THYMELUT（v1.4.0-beta Batch 1）](#开放光谱-lut-库与-thymelutv140-beta-batch-1)
- [RAW 与成像管线](#raw-与成像管线)
- [滤镜预设与 LUT 库（v1.1.0-beta）](#滤镜预设与-lut-库v110beta)
- [108MP 单通道黑白 Linear DNG（v1.2.0-beta）](#108mp-单通道黑白-linear-dngv120beta)
- [有机胶片颗粒（v1.3.0-beta）](#有机胶片颗粒v130beta)
- [SpektraLab 联动与光谱胶片 LUT 包（v1.3.0-beta）](#spektralab-联动与光谱胶片-lut-包v130beta)
- [架构](#架构)
- [Beta 版能做什么](#beta-版能做什么)
- [截图导览](#截图导览)
- [构建与签名](#构建与签名)
- [已测得的 Release 证据](#已测得的-release-证据)
- [设备范围与 Beta 限制](#设备范围与-beta-限制)
- [安全与隐私](#安全与隐私)
- [参与贡献](#参与贡献)
- [许可证与署名](#许可证与署名)

## 红色光晕、布局修复与正式签名 v1.4.0-beta（Batch 2）

**Batch 2 完成 v1.4.0-beta / versionCode 23 交付。** 修复 Batch 1 独立验收的两项阻塞缺陷，新增独立的 CineStill 800T 风格红色光晕，并用既有维护者 keystore 正式签名。20 支 spektrafilm `THYMELUT`、8 款 ColorMatrix、Simplex 颗粒、分类收藏、mono108 与滤镜条单 `Image` 缓存全部保留。

- **设置与兼容。** `halation_strength` 为 `off`（默认）/ `subtle` / `strong`；`halation_bake_jpeg` 默认 `false`，与 `look_bake_jpeg`、`grain_bake_jpeg` 完全独立。两者持久化到 `thyme108_prefs`，进入 poll 快照与 `CameraState`，并作为 schemaVersion=1 预设的可选字段：旧预设缺失时安全回退 `off/false`，新导出为 **49** 字段。LOOK 页新增「红色光晕 · Halation」强度分段、独立 JPEG 写入开关、API 提示及预留的逐 LUT `hasHalationHint`（当前 20 支 SPK 全为 false，不伪造任何 Fotufilm 项）。
- **实时 GPU 预览。** API 33+ 固定顺序 `色彩/LUT → 光晕 → 颗粒`。实际稳定生效的是单 pass 双环 `HALATION_AGSL` 退化路径：BT.601 亮度 Y>0.72 柔膝提取高光，中心样本加两组旋转 8-tap 环（权重 0.18 / 0.52 / 0.30），以暖橙红 `(1.00, 0.22, 0.03)` 加性叠加，再由未改动的 `GRAIN_AGSL` 处理。原因是 `RenderEffect` 为单输入函数树，若没有第二个多输入混合节点，无法把模糊后的高光分支加回原始画面，因此未交付硬件可分离高斯分支。API 29–32 显示明确的“不支持实时光晕预览”提示，JPEG-only 烘焙仍可用；mono108 在预览和中性配对 JPEG 中均抑制彩色光晕。
- **原生 C JPEG-only 光晕。** `look_bake_jni.c` 在颜色矩阵/LUT 后建立 1/8 分辨率高光超额浮点图（108MP 为 **1504×1128 / 6,786,048 bytes**），做双 pass 可分离高斯（subtle σ 4.0 / 增益 0.22；strong σ 6.0 / 增益 0.42），双线性上采样后以同一暖色在 `grain_delta` 之前加性叠加。每 worker 行/列临时缓冲峰值 **48,128 bytes**，原生峰值总计 **6,834,176 bytes**，返回前释放并记录 `halationFreed=true`。三层旋转 2D Simplex 核心未动，仍记录 `grainStateless=1 grainAllocBytes=0`。
- **最终 clean Debug 验收。** APK **71,173,227 bytes**，SHA-256 `1c44f61153fbbbe2a02fc9031e2fe813ec84aa2864071f81fe16de840a2ed7c9`。`v110test:halation` **12/12**，既有 `v110test:grain` **17/17**，`luts14` **7/7**。实时预览 FPS：off **29.28–30.12**，subtle **29.64–30.11**，strong **29.71–30.09**。三组真实 108MP `dng_jpeg`（原色、无 LUT、无颗粒）测得：off 仅 JPEG 编码 **1,418.790 ms**、Java 堆增量 **4.512 MB**；subtle 原生 **2,491.145 ms**、端到端烘焙 **4,130.063 ms**、堆 **10.039 MB**；strong 原生 **2,408.207 ms**、端到端 **3,996.245 ms**、堆 **8.902 MB**。另测一组自定义 TLUT + strong 光晕 + strong/coarse 颗粒融合捕获成功：原生 **12,806.181 ms**、端到端 **14,372.151 ms**、堆 **29.910 MB**；该最重融合路径明显更慢，仅如实记录，不外推。`heapDeltaMB` 是 Java 托管堆变动，不是原生光晕缓冲分配量。
- **RAW/DNG 纯净。** 三张最终 DNG 的 RAW16 均完整写入 **108,576,768** 个样本并精确结束于文件尾，`badRows=0`、`allZeroRows=0`、最大值 1023，高 ISO 孤立零值分别 20 / 10 / 18。RAW16 与 IFD0 预览从不进入 JPEG 烘焙路径，原生与应用日志均为 `dngUntouched=true` / `ifd0Untouched=true`。提取的 IFD0 预览为 RGB JPEG（存储 1504×1128、Orientation 6）。对未调色 IFD0 应用同参数离线光晕模型后，subtle、strong 成片与预测的 MAE 下降，off 对照反而上升（subtle **4.91941→4.90223**；strong **4.96656→4.43874**；off 对匹配 subtle 预测 **4.42909→4.60374**）。白色 LED ROI 的红减绿增量在真实配对 JPEG 中明显，在 IFD0 中幅度小得多；三张是独立自动曝光帧，因此这是方向性隔离证据，不是跨帧字节相等 oracle。
- **两项阻塞缺陷修复。** 三语 README、Release Notes 与示例中的宿主机绝对路径全部移除（`leakHits=0`）。横屏 90°/270° 且滤镜条展开时，整套光学水平仪上移 **28u**，使下弧与 `10°/0°/10°` 刻度避开 y450u 的分类胶囊行；0°/180° 保持原座位。四向合成 Debug 旋转截图与 100% 光晕裁切拼图已通过 TopMost 对话框完成人工目检并确认合格。
- **正式本地签名。** `Thyme108-RAW-v1.4.0-beta.apk` **5,938,577 bytes**，SHA-256 `7d2769fdcc219d0fa7150ae7fb744c64164c1681d180e06d5f86316504736207`。`apksigner` 验证 **APK Signature Scheme v3**、RSA **4096**、证书 SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7`（与 v1.3.0-beta 相同）；v1/v2/v3.1/v4 报告为 false。`aapt2` 确认为 `app.thyme108.compose`、versionCode 23、versionName 1.4.0-beta、minSdk 29 / targetSdk 33 / compileSdk 37、非 debuggable。`zipalign -c -P 16 -v 4` 通过。单 DEX **3,236,880 bytes / 16,650 strings**，debug 命中 **0**，production 标记 **71/71**，`nativeDebugProp` 恰 **1**。24 个 LUT 资产与三份许可均与源一致；重建 `libthyme_sof3.so` **95,672 bytes**，SHA-256 `c4e84bac…3436c45d`。签名包比上一版已签名 v1.3 小 259,446 bytes。Mi 10S 上卸载 Debug 后安装该签名包，恢复原用户偏好并完成冷启动、实时预览、滤镜条展开、光晕设置切换、收藏持久化及 C1 预设保存/应用/重启保留冒烟；无项目崩溃或新增 tombstone。
- **已知限制。** Fotufilm 仍为 **转换 0/54、随包 0**，沿用已记录的工具链门禁；`hasHalationHint=true` 为 0，不把 CineStill 800T/400D 说成已内置 LUT。光晕是通用风格效果，不宣称烘焙了 Fotufilm profile。Magisk 侧诊断日志收集仍是待办，不声称已覆盖。API 29–32 实时光晕未在旧设备实跑（只实现 UI 降级文案）；已实测实时路径为 Mi 10S Android 13 API 33。四向截图是合成 Debug framebuffer 状态，不是物理旋转轨迹。未 push、未打 tag、未创建 GitHub Release。

## 开放光谱 LUT 库与 THYMELUT（v1.4.0-beta Batch 1）

**v1.4.0-beta / versionCode 23** 本批只做 Debug 真机验收与 **未签名 Release 审计**，正式签名留待 Batch 2 合入。下方 v1.3 章节保留为该版本的历史记录；其中“八支内置胶片 / `.cube` 资产 / LRU-16”等当前口径已被本节取代。

- **THYMELUT v1 与统一解码模型。** 内置资产为固定小端 `.tlut`：8 字节 magic `THYMELUT`、`uint16 version=1`、`uint16 size=25`、`uint16 flags=0`、`uint16 reserved=0`，随后是 `size³ × 3` 个小端 `uint16` RGB，归一化 `[0,65535] → [0,1]`，R 最快、其次 G、最后 B，隐含域 `[0,0,0]..[1,1,1]`。25³ 文件固定 **93,766 bytes**。`ThymeCube.parseTlut` 严格校验 magic/version/size/flags/reserved/精确长度，并产出与用户 `.cube` 相同的不可变 `ThymeCube`，直接复用 `CUBE_AGSL`、CPU 缩略图与原生 `nativeBakeCube` / `nativeBakeCubeGrain`；用户导入与 `ThymeCube.parse` 完全未改。已解析表 LRU 扩为 **32**；内置加载仍校验资产长度与 SHA-256。
- **spektrafilm 全部 20 支。** 离线烘焙遵循 **Andrea Volpato / spektrafilm** 上游 `https://github.com/andreavolpato/spektrafilm` 的 **`3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`**，采用 25³、display-referred sRGB → sRGB `[0,1]`、`1lut`、`stops_above_midgray=3.0`、`cam16ucs`；四支反转片直扫无相纸，负片配对应相纸。原 8 个 id 与浮点数值保持完全一致，全部 8 个 ColorMatrix id 亦保留。新增为 X-Tra 400、Ektachrome 100、Ektar 100、Kodachrome 64、Portra 160、Portra 800、Portra 800 Push 1/2、Ultramax 400、Verita 200D、Vision3 200T 与 50D；新 Kodak 负片按上游 `target_print` 配 Portra Endura。根目录与资产内 `LICENSE-SPEKTRAFILM.txt` 逐字节不变（`7a492239…f6b7e3`）；以 **CC BY-SA 4.0** 同许可分发，并注明二进制格式转换及 uint16 量化修改。
- **精度与离线检查。** 对全部 20 支做了穷举往返验证（超过“随机至少五支”要求）：最坏节点/通道误差 **7.62949e-6**，小于 `1/65535`；ColorChecker 24 最坏 ΔE00 **0.002779**，小于 0.01。仓库外证据保留浮点母版与可复现烘焙脚本，Git 只提交二进制衍生文件、manifest 与许可证。20 张单胶片板加 4 张全库板覆盖 ColorChecker 24、肤色、户外天空/建筑与桌面静帧；所有渲染有限、无全黑/全白帧，亮度相关最低 **0.96898**，这些输入上无真白裁剪。可用的 spektrafilm 运行时集合没有黑白胶片，Fotufilm 门禁又未产出，因此黑白片量化样本不可得；改为验证全部 20 支可用胶片（含高饱和反转片）。
- **Fotufilm 合规与硬门禁。** 固定署名：**MUAStudio Inc. / Fotufilm**、`https://fotufilm.com`、`https://github.com/DhaliwalX/fotufilm-engine` 的 **`39cdc688ab6864daeb7b58e902384a100b2ef9de`**、**CC BY-SA 4.0**。仅上游 `licenses/FILM-PROFILES.json` 列出的 54 支运行时胶片可参与；`LICENSE-FOTUFILM-PROFILES.txt`（`4fe8b23d…a9daa`）与 `LICENSE-CC-BY-SA-4.0.txt`（`0bdfb020…54ec5`）已逐字节复制到仓库根与 assets。Windows 入口 `tools/build-desktop-engine-windows.ps1 -VogelOnly` 因缺少必须由 macOS/Linux `prepare-windows-engine-assets.sh` 预生成的 `build/windows-assets` 失败；CMake 配置因缺少 `flatc` 失败，同时无 `slangc`/Vulkan 头文件。15 分钟门禁据此停止：**转换 0/54、随包 FOTU 资产 0**；未猜参数、未用合成示例、未解包第三方 APK、未 vendor 上游源码。后续若转换，仅允许将运行时 profile 转为 25³ uint16 `THYMELUT` 并以同一 CC BY-SA 4.0 分发；当前 UI 不宣称已完成转换。
- **分类、来源角标与收藏。** 右下展开滤镜条与 LOOK 设置均提供 `all / fav / neg / slide / cine / bw / creative / user`。SPK 20 支分布为 **neg 11 / slide 4 / cine 5**，bw/creative 为空且 FOTU 为 0。内置星标只写入 `thyme108_prefs` 的 `favorite_builtin_lut_ids`，绝不修改只读 assets 或用户 manifest。设置页新增分类芯片、实心/空心星标与 `SPK`/`FOTU` 来源角标。滤镜条四向保持同一固定 framebuffer 座位：胶囊文字原地旋转、只组合当前分类可见卡片、单 `Image` + 180 ms 节流路径不变；展开时人像方向的光学水平读数让位，避免与新增分类行相撞，并检查 0/90/180/270° 下与 RawStackMarker、水平仪及握手提醒的几何关系。
- **真机验收与包审计。** Mi 10S Android 13 上最终 clean Debug APK `0d7d8c71…fbe354`（71,140,459 bytes）通过 `luts14` **7/7**、重启验证 **2/2**：20/20 严格有限解析，第二轮 20 次全命中，第 33 个唯一 id 才首次淘汰，LRU 顺序保留，畸形 TLUT 头拒绝 7/7。预热后 Velvia 解析中位 **0.2302 ms**，同机 ASCII `.cube` **58.61 ms**（254.6×），相对此前 193 ms 记录为 **838.3×**；20 支 TLUT 平均 **0.1386 ms**。设置页星标经杀进程重启与整机重启仍保留。展开滑动期间记录 **27.70–29.92 fps**，无空白卡片；应用进程 CPU 平均 **128.93%** 单核（手势+采样窗口），收起基线 **87.19%**。Ektachrome 100、Ektar 100、Kodachrome 64 三组真实 108MP `dng_jpeg` 均记录 `dngUntouched=true ok=true`，只烘焙全分辨率配对 JPEG，DNG RAW16 负载完整且精确结束于文件尾。最终 **未签名** Release APK **5,909,905 bytes**，SHA-256 `b782a81a1a5e14e3eb54f6b497595b769c552d8e250331e8cc49b2a7b2dce782`；单 DEX **3,224,356 bytes / 16,575 strings**，debug 命中 **0**，production 标记 **56**，`nativeDebugProp` 恰 **1**。24 个 LUT 资产与源逐字节一致（20 TLUT 原始 1,875,320 B / APK 内压缩 1,851,006 B，占 **31.32%**）；DEX 54.56%、原生库 2.12%、`resources.arsc` 2.31%、manifest+许可证 0.32%、其他条目 8.31%、容器开销 62,885 B。JNI 库未改，仍 89,488 B `d49490fd…2db76c`。测试 MediaStore 行与私有文件已删除，官方原偏好逐字节恢复。完整报告与证据：本地发布验证包（保留在仓库之外）。

## 为什么存在 Thyme108 RAW

传统手机相机在照片进入相册之前，就把传感器测量值变成了一张成品图片：去马赛克、降噪、锐化、色调映射和压缩都在厂商的图像信号管线中完成。这样的输出很方便，但最终像素已不再是传感器测量结果的忠实记录。

Thyme108 RAW 在它专门为之打造的这一款设备上选择了另一条路。它通过手机既有的 108 MP 采集环境取得 **12032×9024、10-bit Bayer RAW16** 帧，并将 CFA 平面本身封装进独立的 DNG 1.4 容器。此后，摄影师可以自行决定如何去马赛克、降噪、平衡色彩并渲染图像。Thyme108 提供采集、压缩、校准与检查工具；它并不假装一部手机就是通用的可换镜头相机。

这套系统是构建在保留的 Camera2 引擎（`app.camprobe`）之上的净室 **Kotlin + Jetpack Compose Material 3 Expressive** 应用。它不包含嵌入式浏览器 UI。其原生处理核心由本仓库中的 C 源码编译而来。

## RAW 与成像管线

### 从传感器帧到 DNG

```text
 Xiaomi Mi 10S · S5KHMX
          │  KernelSU + flashed Thyme108 B2 Proxy module (required)
          ▼
 12032 × 9024 RAW16 Bayer · actual stream phase GRBG
          │  length / integrity checks; no vendor library bundled in this repo
          ▼
 ThymeDngWriter — standalone DNG 1.4 CFA writer
   ├─ uncompressed RAW16 (Compression 1)
   └─ adaptive SOF3 lossless (Compression 7) ──failure──▶ uncompressed fallback
          │  optional calibration/profile metadata; pixels are not rewritten
          ▼
 MediaStore / DCIM · DNG (+ optional paired full-resolution JPEG)
          │
          ├─ Quick Review · IFD0 preview · 100% BitmapRegionDecoder on JPEG
          └─ optional before writing: LinearRaw RGB16 → BIN 2×2 / 3×3 · STACK · HDR
```

- **全分辨率 CFA 采集。** `LegacyActivity` 以 `W = 12032`、`H = 9024` 启动相机。RAW 帧是单通道 Bayer 马赛克，标称 10 位范围被打包进 `uint16` 字中（诊断范围 `0..1023`，黑电平基准 `64`）。实际 B2 数据流经实测为 **GRBG**，尽管平台报告的是 RGGB；元数据和 LinearRaw 内核均遵循经验证的 GRBG 相位。未压缩 RAW 载荷为 **217,153,536 bytes**（`12032 × 9024 × 2`）。
- **封装前的完整性校验。** RAW 路径刻意保持保守：设备上已安装的 B2 代理环境必须匹配已知的厂商库哈希，应用会检查返回帧的长度，并抽样检查全零或未完成数据，拒绝发布不完整的 DNG。它从不写入厂商库文件；`ThymeB2Bridge` 通过 `su` 与已安装的环境通信。如果该桥接不可用，普通 JPEG 拍摄仍可继续，但那**不是** 108 MP DNG 拍摄。
- **自有 DNG 写入器。** `ThymeDngWriter` 直接使用 `java.io` 写入 TIFF/DNG 结构，不依赖 Android 的 `DngCreator`。校准、方向、曝光元数据、可选 LSC 操作码、裁切和 Look 标签将在下文说明。原生编码器以只读方式读取 RAW 数据，发布文件则作为 `image/x-adobe-dng` 交给 MediaStore。

### 必需的 KernelSU 模块 — Thyme108 B2 Proxy

> **相机应用自身无法启用 108 MP RAW。** 要使用真正的 RAW/DNG 管线，Xiaomi Mi 10S 必须已经运行 **KernelSU**，并安装、启用且激活作者的 **Thyme108 B2 Proxy** KernelSU 模块。它是**必需的运行时组件**，不是可选配件。本 Git 仓库不追踪任何 root 二进制、模块二进制、厂商代理源码或密钥。

请使用与本 Beta 匹配的模块发布版本：**Thyme108 B2 Proxy `v0.3-dma-sync-integrity`（versionCode 3）**，作者为 **L1daye**。其声明描述为“Runtime raw16 proxy with DMA-BUF cache invalidation and bounded whole-frame completion gate; keep mode off for daily use.”

1. 在 Mi 10S 上打开项目的 [GitHub Releases 页面](https://github.com/L1daye/Thyme108-RAW/releases/tag/v1.0.0-beta)，下载模块资产 **`Thyme108-B2-Proxy-v0.3-dma-sync-integrity.zip`**，并对照随附的 `SHA256SUMS.txt` 校验其 SHA-256。该模块仅作为匹配设备/固件的 Release 资产分发，从不提交到源码。
2. 在 **KernelSU Manager** 中将该 ZIP 安装为模块，重启手机，并确认 **Thyme108 B2 Proxy** 已列出、启用且处于活动状态。请先备份设备并理解 Root/模块风险；这是应用之外的设备侧改动。
3. 启动 Thyme108 RAW。第一次真正的 RAW 拍摄会调用 `su`；出现提示时，请在 KernelSU Manager 中批准 **Thyme108 Compose** 的超级用户请求。若未授予该权限，应用会报告 B2 不可用，并回退到普通 JPEG。
4. 应用只通过受保护的 RAW 拍摄桥接来激活代理，并在工作结束后恢复 `off` 模式；不要在日常使用中让诊断性的 `raw16` 模式保持开启。如果模块缺失、已禁用或不受支持，应用仍可构建、启动、预览并拍摄普通 JPEG，但**无法获得 DNG、SOF3 和 LinearRaw**。

该模块要求与下文两项面向用户、可选的 Root 实验室开关相互独立：后者仅在逐项额外同意后控制背光/充电，而 B2 模块及其初始 KernelSU 授权是全分辨率 RAW 拍摄的前置条件。

### 三种输出模式

输出选择器在三种状态之间循环。它同时位于相机的工具抽屉和设置中；旧的 `skip_jpeg_on_dng` 偏好会迁移到对应的等价状态，该模式也会存入预设备份。

| 模式 | 写入内容 | 应用内的行为 |
|---|---|---|
| **`dng_only`** — 仅 DNG | 一个独立的**单 IFD** DNG，不请求配对 JPEG。 | 纯 RAW 优先工作流。DNG 仍可使用 SOF3 无损压缩。Quick Review 显示专业占位图而非内嵌预览，并禁用 100%；真实 RAW 统计仍可用。 |
| **`dng_jpeg`** — 双存 *（默认）* | 一个**双 IFD DNG**（IFD0 同帧缩小预览 + SubIFD0 Bayer RAW）**以及一张 12032×9024 的配对全分辨率 JPEG**。 | 两者兼得：DNG 保留原始 CFA 供处理，独立 JPEG 则可快速打开，并提供清晰的 100% 检查源。最终录制的双存拍摄用的就是这一模式。 |
| **`jpeg_only`** — 仅 JPEG | 一张 12032×9024 JPEG。 | 绕过 108 MP B2/RAW/DNG 路径、RAW 统计、SOF3、LSC 与 LinearRaw。UI 将仅 DNG 控件置灰。Quick Review 直接解码该独立 JPEG，绝不假装存在 DNG。 |

最终 Phase 5A R8 包已检验完整状态机。其完整的暂停／双存路径实际写出了 **217,301,072-byte DNG + 23,352,067-byte 配对 JPEG**。候选包的检查覆盖了三种模式各自不同的 Quick Review 卡片，包括正确联动删除对应的相册/私有对象。

### SOF3 无损压缩

SOF3 是由 [`sof3_jni.c`](app/src/main/jni/sof3_jni.c)、[`sof3_k2_core.h`](app/src/main/jni/sof3_k2_core.h) 与 Java 桥接 [`ThymeSof3.java`](app/src/main/java/app/camprobe/ThymeSof3.java) 构建的原生 C 编码器，并与 LinearRaw 一同编译进 `libthyme_sof3.so`。它是一项可选启用的设置；未压缩 DNG 仍是回退方案。

- **无损 predictor-1 分块。** 基准 CFA DNG 被划分为 **47 × 36 = 1,692 个 256×256 采样 tile**（底边必要时补零）。每个 tile 都先做差分预测、统计，然后用各自独立的、面向 17 个差值符号的**自适应规范 Huffman 表**编码，采用 JPEG SOF3 predictor-1 格式。该编解码器旨在重现原始 16 位采样，而不是像有损 JPEG 那样丢弃噪声。
- **按 tile 多线程。** 原生 worker 池（在测试手机上最多六个 worker）以原子操作领取 tile。每个 worker 复用各自的 `BitWriter` 和 `uint16` tile 暂存缓冲区，同时通过只读 `mmap` 读取临时 RAW。
- **字节填充是格式的一部分。** 每个输出的 `0xFF` 载荷字节后都紧跟 `0x00`，因此压缩后的熵编码数据不会被误认成标记。编码器会写入最终 tile 长度与仅含头部的 DNG，从而在成功路径上避免再写一份全尺寸 RAW 模板。
- **失败时安全回退。** 如果原生编码失败或返回无效指标，应用会丢弃不完整的压缩中间产物，改为写入普通的未压缩 DNG。已发布的 **Release** 构建会剥离仅用于 DEBUG 的故障注入钩子；回退路径本身是生产代码。
- **实测而非估算。** 在最终 R8 包上，一次真实的 108 MP SOF3 拍摄产生了 **`THYME108_1798102153248.dng` — 96,705,103 bytes**，payload **96,689,487 bytes**，线程 **6**，回退 **none**。即有效载荷缩小了 **2.2459×**，相比未压缩 RAW16 节省 **55.47%**。压缩速度取决于传感器噪声与场景内容；SOF3 是让 RAW 归档体积更实用的可选方式，并不保证每一帧都有固定压缩比。

### LinearRaw 计算路径

第二条原生管线面向希望直接在设备上从 RAW 帧计算较低分辨率 **16-bit RGB DNG** 的摄影师。它实现在 `linear_raw_jni.c` / `ThymeLinearRaw` 中。C 核心按条带流式读取每个 RAW16 输入；Java 从不持有完整 RAW 帧，输出累积器在完成封装后被显式释放。

| 模式 | 原生操作 | 输出 | Release 验证 |
|---|---|---|---|
| **BIN** | 单帧质心对齐的 Bayer 分箱。2×2 使用对称四相位插值；3×3 使用重叠对称归一化，并丢弃最右侧两列输出。 | **2×2 → 6016×4512，27 MP**；**3×3 → 4010×3008，12 MP**。采用 chunky 排列的 RGB16 Linear DNG，固定缩放 `k=64`。 | **在最终 Release 包上实测的是 BIN 2×2：** 162,866,704-byte DNG，payload 162,865,152 bytes，6016×4512，`k=64`，单帧，计算 ≈1.76 s，原生累积器已释放且临时文件已清除。面板/代码中提供 BIN 3×3，但它不是本次 Release 验收拍摄。 |
| **STACK** | 在所选定分箱系数下进行多帧静态平均。面板提供 **3 或 5 帧**；默认值为 3。 | 对应分箱尺寸的 RGB16 Linear DNG。 | **未在 Release 验证轮中重拍。** 有意义的测试需要真正静止的相机。 |
| **HDR** | 三曝光融合（三帧，加权 RGB16 输出，带高光余量元数据）。 | 带 HDR 配置文件元数据的 RGB16 Linear DNG。 | **未在 Release 验证轮中重拍。** UI 中存在入口并不能作为 Release 测试已完成的证据。 |

Linear DNG 与 108 MP CFA DNG 是不同产物：它已经过去马赛克并缩放为 RGB16。因此该路径不使用 SOF3 压缩，且对于普通 108 MP 拍摄，面板会恢复为 OFF。不能因为 UI 中存在这三种模式，就宣称最终 Release 构建已逐一重拍过每种模式。

### 校准、元数据与无损标记

Thyme108 会写入 RAW 处理软件解释这次拍摄所需的数据，并清楚区分改变像素的处理与仅改元数据的选择。

- **镜头阴影校正（LSC），可选。** `ThymeLsc` 将校准得到的原始 camera0 `13×17×4` LensShadingMap 保存为 **`OpcodeList2` 中恰好 3,908 bytes** 的四个 GRBG `GainMap` 操作码。启用 LSC 时，这些操作码会写入 CFA DNG；R8 候选构建已验证其可与 SOF3 一同工作，并报告 `opcodeBytes=3908`。它属于实验性功能，默认 OFF，且对中性 Linear DNG 输出跳过。RAW 处理软件必须理解 DNG GainMap 操作码，校正才会生效；应用不会把该校正烘焙进 Bayer 数值。
- **校准色彩与手动白平衡。** DNG 携带由 S5KHMX 校准推导的 `ColorMatrix1` 和 `ColorMatrix2`（D65 / 6504 K 与 Standard Light A / 2856 K）。手动白平衡通过在 **mired 空间**中插值这些矩阵来建立增益模型，将 CIE 白点乘过矩阵，归一化至 `G=1`，再以绿↔洋红修调施加 tint。它使用这份自有静态校准，是因为受测 HAL 使运行时传感器色彩变换特征不可用。应用内手动 WB UI 覆盖 2000–10000 K 与 tint −50…+50，并提供多帧灰卡采样选项以获得实测中性；它并不声称适用于任何光源的通用校准。
- **`DefaultUserCrop` — 不裁切像素的构图标记。** Pro 画幅控制提供 4:3、3:2、16:9、65:24 和 1:1。默认的 4:3 不写入裁切标签。其他比例会以存储 RAW 坐标写入 DNG **DefaultUserCrop `0xC7B5`**，类型 RATIONAL[4]。RAW、内嵌预览和配对 JPEG 的像素仍保持全尺寸；只把推荐构图传达给 DNG 读取器。
- **`ProfileLookTable` — Look 提示，而非烘焙滤镜。** 启用“DNG lossless Look metadata”并选择某个内置预览 Look 后，写入器只在根 IFD0 添加 Adobe 配置文件标签：`ProfileName`、`ProfileLookTableDims`、`ProfileLookTableData` 和 `ProfileLookTableEncoding`。Bayer 像素不受影响；兼容的 RAW 处理软件可以无损方式应用该 Look。它默认 OFF。用户导入的 `.cube` 是仅限预览的功能，不会作为 DNG 元数据嵌入。
- **EXIF 与隐私控制需主动启用。** 可选 EXIF 卡片仅在明确启用并填写后，才添加作者、版权和 GPS；这些默认全部关闭。解释文件所需的相机与曝光标签，与这些个人信息字段分开处理。

### 真 RAW 诊断与 Quick Review

- **采用确定性采样的真 10-bit RAW 统计。** 取得 RAW 帧后，`ThymeRawStats.nativeAnalyze` 通过六个原生 worker 以只读方式映射打包 RAW16 Bayer 数据，并返回 265 个值。它在棋盘同余网格上抽取**十六分之一的 2×2 GRBG 块**，读取每个入选块的全部四个物理采样：受验证的帧检查了 **108,576,768 个采样中的 6,786,048 个 = 6.25%**。UI 报告裁切采样（标称 **≥1023**）、零值采样及其最长连续零游程、低于黑电平下限的采样（**<64**）、最小/最大/均值，以及 R、G、B 与 luma 的 **64-bin 直方图**。这些是对已采集 RAW 数据的测量，而非 8-bit 预览估计；由于该诊断采用抽样，可能漏掉罕见的孤立缺陷，因此它不同于保护 DNG 发布的 RAW 完整性闸门。拍摄动态反馈与这些最终数值相互独立。
- **无需离开相机的 Quick Review。** 保存后会更新缩略图。点击缩略图时，原生 Compose 会从真实缩略图边界形变至全屏审阅。DNG 的 FIT 模式加载内嵌 IFD0 预览，`jpeg_only` 则加载独立 JPEG；点击 100% 会在配对/私有 JPEG 上执行真正的 **`BitmapRegionDecoder` 1:1 区域解码**。拖动会显示不同的裁切区域，而不是拉伸低分辨率预览。信息卡会随输出模式变化：
  - **双存 / RAW：** “真 10-bit RAW · 参数卡”，真实 RAW 直方图与诊断，加上配对 JPEG 信息。
  - **仅 JPEG：** “全分辨率 JPEG · 信息卡 / JPEG ONLY · 独立输出”，不声称具备 RAW 统计或 SOF3。
  - **仅 DNG：** 单 IFD 专业占位图；由于没有内嵌 JPEG 预览，100% 被禁用，而 DNG 仍带有真实 RAW 统计。
- **联动删除是明确的。** 删除一张拍摄会再次确认，并按当前模式移除匹配的 MediaStore 行和私有工作副本（DNG + JPEG + 私有副本，或仅 JPEG 行及其私有全分辨率文件）。它不会静默删掉同一配对中另一侧的文件。

## 滤镜预设与 LUT 库（v1.1.0-beta）

v1.1 把创意调色集中到独立第 3 页「滤镜预设」，并在取景框上增加可选的实时滤镜条。取景预览由 GPU 调色；只有明确开启的 JPEG 烘焙才会改变 JPEG 像素，DNG RAW16 永不被烘焙改写。

<p align="center">
  <img src="docs/media/13_live_filter_strip.png" width="300" alt="取景框上展开的实时滤镜条，显示真实调色缩略图、强度滑杆与 JPEG 烘焙开关">
  <img src="docs/media/14_settings_look_presets.png" width="300" alt="第 3 页滤镜预设：原图加 8 款内置胶片预设、强度滑杆和私有 3D LUT 库">
</p>

- **原图 + 8 款内置胶片预设**：原图（`off`）、生动、高反差黑白、黑金、胶片暖调、冷青负片、哑光低反差、日系、青橙。旧有四个矩阵系数保持逐字节不变，新预设为克制的标定增量，由 `ThymeLooks` 单一真源驱动。
- **0–100% 强度**：内置矩阵按强度从恒等矩阵插值到标定风格；自定义 `.cube` 在 AGSL 中把原色与三线性采样结果按强度混合。0% 即原图；GPU 预览与持久化强度同步，调节强度不重建 cube 纹理。假色、波形、直方图、ETTR、灰卡和真 RAW 诊断仍读取未调色路径。
- **多 `.cube` LUT 库**：保存在应用私有 `files/luts/`，以原子 `manifest.json` 管理，内部文件名由 ID 而非显示名派生。系统文档选择器支持多选导入及逐文件拒绝。严格解析要求 UTF-8、十进制有限数、`LUT_3D_SIZE` **2–33**、文件 **≤4 MB**、DOMAIN 在 `[0,1]` 内且递增、输出在 `[0,1]` 内。支持**收藏、上移/下移排序、重命名、二次确认删除、选择**；删除当前 LUT 立即清除并回到原图。旧单文件 `files/looks/imported.cube` 只迁移一次且不删除源文件；解析缓存 LRU 上限 16。
- **实时缩略图条**：四向统一固定在取景框右下角，仅按钮图标和方形卡片内容原地旋转。展开后显示真实调色缩略图、强度滑杆与烘焙胶囊。离屏多段遮罩在**左右两侧产生柔边渐隐**并保留内边距，不再硬裁切。仅可见卡片由离屏单源未调色预览按需渲染；原生节流 140 ms，UI 最快每 180 ms 接受一个可见批次。每张卡只有一个 `Image`，直接显示最新不可变位图；无退出层溶解、透明度重置或逐帧缩放脉冲，被替换的已发布位图由 GC 安全回收，绝不定时 `recycle`。收起、暂停时不采样；拍摄/结果提示与非正向假色会收起滤镜条，陀螺仪警告不再锁死；mono108 接管预览时停止彩色滤镜采样并提示 RAW 控制中。
- **仅 JPEG 的原生 C `-O3` 原地烘焙**：仅在 `jpeg_only` 或 `dng_jpeg` 的配对 JPEG 路径按需启用，使用拍摄快照中的 Look、强度与 LUT。`look_bake_jni.c` 以 **`-O3`** 编入同一 `libthyme_sof3.so`，最多 8 线程按 2×2 色度块原地改写调用方拥有的 12032×9024 NV21；无全幅 ARGB、无帧大小原生 scratch。真机 108MP 实测 Java 堆增量 **5.035–8.805 MB（约 5–9 MB）**，原生变换加 JPEG 编码约 **2.84–4.06 s**。DNG RAW16 与内嵌 IFD0 预览走独立未调色缓冲：烘焙后的 DNG 配对实拍中，保留的 RAW16 临时文件与 DNG payload 逐字节相同，内嵌预览保持原色而配对 JPEG 带暖调。烘焙失败回退原色 JPEG，不丢弃 DNG。

v1.1.0-beta 随后修复三项实测问题：横屏 optical R/P 读数板内移到 **111u** 避开 raw-stack 标记；真实 `gyroWarn` 不再阻塞或强制收起滤镜条；缩略图闪烁通过上述单图、GC 退休发布路径消除。7.4 s 真机录屏无黑帧或亮度塌陷，修复后无新增 RenderThread 崩溃。

## 108MP 单通道黑白 Linear DNG（v1.2.0-beta）

> **这是由 S5KHMX Bayer CFA 在线性域合成的单通道黑白 Linear DNG，不是无 CFA 硬件黑白传感器的原始输出。** 物理传感器仍采集普通 12032×9024 GRBG RAW16 马赛克。mono108 是计算 RAW 的第五个模式，不替代普通 CFA DNG；**27MP/12MP 的 BIN、STACK、HDR 仍是彩色三通道 RGB16 LinearRaw**。

<p align="center">
  <img src="docs/media/15_mono108_panel.png" width="300" alt="计算 RAW 面板的黑白108模式，显示中性、黄镜、橙镜、红镜、绿镜五档光学滤镜与完整合成声明">
</p>

### 线性合成与五档权重

mono108 为单帧。原生核按重叠 **256 行条带**、上下 2 行 halo、左右钳制读取原始 RAW16，使用 `pread` 行窗口与最多 8 线程。逐物理 Bayer 站点扣减真实 `linearBlackR/G/B`，在线性域执行精确 **5×5 Malvar-He-Cutler 去马赛克**，按运行时 CFA（实测 GRBG）取色；白平衡增益取自 `AsShotNeutral` 倒数，再与归一化光学滤镜权重混合，按 `scaleK=64` 量化到 `uint16`、`scaledWhite=61376`。同时只驻留一个校正 float band、一个 mono `uint16` band 和一行 scratch，实测工作集 **18,701,888 bytes**，没有全图 float×3/RGB accumulator，Java 堆不持有全幅 RAW。

| 滤镜 | 含义 | 归一化 R/G/B 权重 |
|---|---|---|
| `neutral` | 全色中性（Rec.709 权重） | 0.2126 / 0.7152 / 0.0722 |
| `yellow` | 黄镜 | 0.42 / 0.55 / 0.03 |
| `orange` | 橙镜 | 0.65 / 0.34 / 0.01 |
| `red` | 红镜戏剧黑天 | 0.85 / 0.14 / 0.01 |
| `green` | 绿镜人像 | 0.12 / 0.80 / 0.08 |

所选权重同时驱动 GPU 黑白预览与合成 DNG；配对 JPEG 与 IFD0 预览强制为精确中性灰。彩色滤镜/Look 元数据不进入该路径；离开 mono108 恢复此前彩色预览 Look。

### DNG 容器、标签与 SOF3

输出为 12032×9024 独立 DNG 1.4 LinearRaw：**`SamplesPerPixel=1`、`BitsPerSample=16`（标量）、`PhotometricInterpretation=34892 (LinearRaw)`、`PlanarConfiguration=1`、`BlackLevel=0` 标量、`WhiteLevel=61376` 标量**，压缩为 1（未压缩）或 7（SOF3）。**不写 CFA/Bayer 元数据，不含 OpcodeList2、ColorMatrix、AsShotNeutral、ForwardMatrix、ProfileLook/ProfileName**；保留 Orientation、裁切与用户主动开启的 EXIF/Artist/Copyright/GPS。没有 Bayer LSC opcode 或色彩矩阵。

SOF3 为 **1692 个单分量 256×256、16-bit predictor-1 tile**（47×36，右/下补零），按编解码设计为无损。相对 217,153,536 B 未压缩载荷，真实 neutral 标板 SOF3 payload **145,073,481 B，省 33.19%**；彩色桌面 neutral/red/green payload 为 **139,012,893 / 139,761,495 / 139,244,724 B，分别省 35.98% / 35.64% / 35.88%**。对应 DNG 文件 neutral 标板 145,259,033 B，彩色场景 139.17–139.92 MB。真机未压缩合成 2.63 s，SOF3 合成+编码 4.04–5.88 s，Java 堆增量 3.49–10.09 MB，均为 8 原生线程。

### 第三方解码与滤镜实测

五份真机 DNG 为：neutral 未压缩标板、neutral SOF3 标板、彩色桌面 neutral/red/green SOF3。**LibRaw 0.22.2（rawpy 0.28.0）**全部识别为 `RawType.Flat`、`num_colors=1`、raw 形状 `(9024,12032) uint16`，postprocess 为 `(9024,12032,1)` 真单通道。**darktable 5.6.2 全部 5/5 导出成功**；darktable PNG 是 RGB 容器，通道最大差 ≤1/255（平均范围约 2.7e-5，超过 1/255 的像素为 0），属于输出取整，不是源文件带色。所有配对 JPEG 与内嵌 IFD0 预览精确 `R==G==B`、最大通道范围 0，Orientation 与 RAW 一致。100% 标板裁切为真实噪点、连续边缘，无 Bayer 棋盘格。

<p align="center">
  <img src="docs/media/16_mono108_filters_compare.png" width="100%" alt="同一彩色桌面场景经 LibRaw 解码的 mono108 中性、红镜、绿镜对比；红镜压暗蓝色模型并提亮暖粉耳机，绿镜保留蓝色层次">
</p>

neutral/red/green 为不同真实拍摄帧，因此每帧先除以同帧中性墙面 ROI 归一化。相对 neutral，红镜使蓝色模型 ROI **−31.30%**、粉色耳机 **+14.22%**；绿镜使蓝色 ROI **+5.57%**；黄色鼠标变化较小。这些是顺序帧墙面归一化的相对 ROI 趋势，**不是认证灰卡绝对色度测量**。

<p align="center">
  <img src="docs/media/17_mono108_detail_100pct.png" width="520" alt="neutral SOF3 黑白样张中心 1000×1000 原生像素未缩放裁切，显示连续标板边缘与真实颗粒，无 Bayer 棋盘格">
</p>

上图为 **1000×1000 原生像素、不缩放**的 100% 中心裁切；仓库展示副本压缩为 128 级灰度调色板以控制体积。未压缩与 SOF3 neutral 标板是两次独立实拍（Pearson r 0.9997367，MAE 0.729/255），不声称同帧 bit-exact 编解码对照。

## 有机胶片颗粒（v1.3.0-beta）

**v1.3.0-beta / versionCode 22** 新增可选的富士风纯亮度有机胶片颗粒。设置第 3 页「滤镜预设」新增「胶片颗粒」卡片：强度 **关 / 弱 / 强**、大小 **细 / 粗**，以及独立开关 **直出 JPEG 写入颗粒**。底部滤镜条布局未改；Pro 页 Look 摘要仅在颗粒非关时追加 `· 颗粒 弱/强`。**DNG RAW16 像素与 DNG IFD0 预览始终 100% 无颗粒**，只有 JPEG 写入。

- **统一模型**：用三层旋转的 2D Simplex 噪声（等边三角格点、径向核）替换旧的二层方格 value noise。频率按短边 `min(w,h)` 归一化：细 **1400 / 2300 / 3550**，粗 **750 / 1250 / 1950**；层权重 **0.50 / 0.38 / 0.28**，归一化增益 **1.635**。三层旋转/偏移/salt 为 `(0.94275467,0.33348709)/(11.3,47.9)/0.0`、`(-0.30901699,0.95105652)/(73.7,19.1)/0.61803399`、`(-0.80901699,-0.58778525)/(37.1,91.7)/0.38196601`；斜变换 `F2=0.36602540378`、`G2=0.21132486540`，核 `q=max(0,0.5-r²)`、`w=q⁴*16`。旧 `fract(fu*0.1031)` 与 `(px-2.23029)*(py+2.27309)*80.61391` 哈希已彻底移除；`grain_hash(ix,iy,s)` 为 C 与 `GRAIN_AGSL` 逐行同构的纯浮点两轮交叉哈希：`a=fract(ix*.3183099+iy*.3678794+s*.2718282)`、`b=fract(ix*.1732051-iy*.2236068+s*.4142136)`、`c=fract((a+1.618034)*(b+2.718282)*17.31)`、`a2=fract(a+c*7.13+b*3.71)`、`b2=fract(b+c*11.37+a*5.19)`、返回 `2*fract((a2*b2+c)*43.7585)-1`。每层 `s=fract(seedf*1021+salt)`，保证 float32 下相邻 seed 0/1 明显不同。无 `uint`、无 `sin`、无格点表、无 `malloc`、无逐次 scratch，**O(1) 零堆分配**。振幅表保持弱 **5.0/5.2**、强 **11.5/12.0**，非对称 BT.601 Y 权重不变。
- **原生烘焙与 GPU 预览**：`look_bake_jni.c` 与 `GRAIN_AGSL` 使用同一三层径向 Simplex 核、交叉哈希、权重、增益与 seed 映射。mode 2 只改 Y、从不读写 U/V；mode 0/1 在矩阵/`.cube` 调色后融合同一亮度增量，并支持 mono108 灰阶。DNG RAW16 与 IFD0 预览永不经过颗粒核。`GRAIN_JPEG_BAKE` 记录 elapsed/native/encode、`heapDeltaMB`、`uvUntouched`、`dngUntouched=true`；原生日志保留 `grainStateless=1 grainAllocBytes=0`。API 33+ 预览固定 seed `0x108A53`；API 29–32 关闭颗粒预览并如实提示。
- **持久化与预设**：新增 `grain_strength`（默认 off）、`grain_size`（默认 fine）、`grain_bake_jpeg`（默认 false，独立于 `look_bake_jpeg`）。三者是 schemaVersion=1 预设的可选字段，旧备份可导入，缺省回退 off/fine/false；新导出 47 字段。
- **Mi 10S 实测（Debug v1.3.0-beta）**：`v110test:grain` **17/17 PASS**。mode 2 U/V 逐字节差 **0**；中调 delta 标准差强细 **4.115**、强粗 **4.286**、暗部 Y=10 **0.566**、高光 Y=240 **0**；均值 **−0.0057**；弱<强方差单调；同 seed 逐字节可复现、异 seed 不同；新增相邻 seed 硬断言：seed 0/1 有 **244,937 / 262,144** 像素不同（最大 |Δ|30）。新增 512×512 中调 2D FFT 硬断言：强粗 8 方向各向异性 **1.3246**（门槛2.2）、所有 lag≥32 归一化自相关最大绝对值 **0.00989**（门槛0.08）；强细 **1.1662 / 0.00920**。精确 12032×9024 强粗 ROI 标准差 **4.309**。全部 **41** 条原生日志均 `grainStateless=1 grainAllocBytes=0`。真机 108MP q95 `jpeg_only`：强/粗 native **8,294 ms**、编码 **1,329 ms**、总计 **16,128 ms**、`heapDeltaMB=17.193`；强/细 **7,522 / 1,447 / 14,987 ms**、**15.504 MB**；弱/粗 **7,419 / 1,343 / 14,137 ms**、**14.965 MB**。五次真实 108MP 烘焙 native **6.49–8.29 s**、Java `heapDeltaMB` **13.16–17.90 MB**；这是更长 CPU 烘焙期间测得的 Java 堆变动，不是颗粒原生分配（描述符仅栈上，`grainAllocBytes=0`）。GPU `agsl_grain_only` 预览 **29.79 fps**、`grainError=""`。同 ROI 800×800 白墙 FFT 各向异性 强/粗 **1.320→1.191**、强/细 **1.267→1.186**、弱/粗 **1.373→1.297**；维护者在置顶窗口检查 100% 强/弱对比板并确认通过。

## SpektraLab 联动与光谱胶片 LUT 包（v1.3.0-beta）

### Quick Review → SpektraLab 外部暗房

Quick Review 在原有三个操作按钮下方新增一条全宽 Material 3 胶囊按钮：烧瓶图标 + **「用 SpektraLab 冲洗」**。只有真实 DNG 记录（`dngUri` 非空且非 `jpeg_only`）才可用；仅 JPEG 时按钮置灰并显示 **「仅 DNG 支持外部暗房冲洗」**，点击不会启动任何组件。Manifest 仅追加 `<queries><package android:name="app.spektralab" /></queries>`，其余权限、导出 Activity、FileProvider 与仅回环明文配置逐项未动。

点击后构造 `Intent(ACTION_VIEW)`：`setPackage("app.spektralab")`、`setDataAndType(Uri.parse(dngUri), "image/x-adobe-dng")`、`addFlags(FLAG_GRANT_READ_URI_PERMISSION)`。若精确 DNG MIME 的 `resolveActivity` 为空，再以 `image/*` 重试；捕获 `ActivityNotFoundException` / `SecurityException`。两者均不匹配时弹出主题化 M3 对话框：**「未安装 SpektraLab（包名 app.spektralab），安装后即可一键传送 108MP DNG 进行物理光谱显影」**。联动不调用 `onClose`，QuickReview 的返回、关闭与联动删除逻辑保持原样。Mi 10S 已安装 SpektraLab **v1.7.4t**，真机日志：`SPEKTRA_LAUNCH result=launched action=android.intent.action.VIEW package=app.spektralab type=image/x-adobe-dng data=content://media/external/images/media/1000070404 flags=0x1 grantRead=true`；经 MIUI 应用联动确认后，前台为 SpektraLab `MainActivity` 并显示所收 DNG 的桌面缩略图。返回后 QuickReview 记录与提示仍在，源 DNG SHA-256 未变化（`52663527…f4fc6a`）。本工作未从网络下载或安装任何第三方 APK。

### 只读 spektrafilm 光谱包（CC BY-SA 4.0）

APK 内置八支由 **Andrea Volpato** 的 [spektrafilm](https://github.com/andreavolpato/spektrafilm) 离线确定性烘焙的 `.cube` 衍生作品；上游精确 commit **`3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`**（spektrafilm 0.3.4）。上游以 **CC BY-SA 4.0** 发布胶片档案、LUT 及直接衍生作品，许可证原文为其 `SPEKTRAFILM_LICENSE.txt`；该文件逐字节原样复制为仓库根目录 [`LICENSE-SPEKTRAFILM.txt`](LICENSE-SPEKTRAFILM.txt)，并原样置于 `app/src/main/assets/luts/`（SHA-256 `7a492239d6c6dd419f5ab730e43501bf7c2bcf6465003ca1f89ee62854f6b7e3`）。[`NOTICE`](NOTICE) 记录作者、来源、commit、修改内容，并区分本项目原创代码/美术的 GPL-3.0 与本光谱资产包的 CC BY-SA 4.0；仓库不包含 spektrafilm 源码。

| 稳定内置 id | 短名 | 胶片与冲印 |
|---|---|---|
| `builtin_fuji_provia_100f` | Provia | Fujifilm Provia 100F 反转片——直接透射扫描，**不套负片相纸** |
| `builtin_fuji_velvia_100` | Velvia | Fujifilm Velvia 100 反转片——直接透射扫描，**不套负片相纸** |
| `builtin_fuji_pro_400h` | 400H | Fujifilm Pro 400H 负片 → Crystal Archive Type II |
| `builtin_fuji_c200` | C200 | Fujifilm C200 负片 → Crystal Archive Type II |
| `builtin_kodak_portra_400` | Portra | Kodak Portra 400 负片 → Endura Premier |
| `builtin_kodak_vision3_250d` | 250D | Kodak Vision3 250D 负片 → Kodak Vision 2383 |
| `builtin_kodak_gold_200` | Gold | Kodak Gold 200 负片 → Endura Premier |
| `builtin_kodak_vision3_500t` | 500T | Kodak Vision3 500T 负片 → Kodak Vision 2383 |

八支均为 **25×25×25**、**display-referred sRGB 输入 → sRGB `[0,1]` 输出**、`1lut`、`stops_above_midgray=3.0`、`cam16ucs` 输出色域压缩，并写明 `DOMAIN_MIN 0 0 0` / `DOMAIN_MAX 1 1 1`。sRGB CCTF 解码/编码由上游导出器负责；上游对 encoded-SDR 的默认 `auto`（4.0 stops）在标准静帧上偏亮发灰，3.0 在保持接近源图平均亮度的同时保住胶片层次。上游 GUI 会对正片设置 `io.scan_film=True`，但此 commit 的 CLI builder 总是走相纸链；离线烘焙脚本只覆盖这一管线选择：反转片直接扫描胶片，负片使用匹配相纸。上游数值 LUT 行逐字保留，仅重写注释/TITLE 以准确标注来源。复现脚本、commit、许可证哈希与每支参数在证据目录；运行时只读清单为 [`app/src/main/assets/luts/manifest.json`](app/src/main/assets/luts/manifest.json)。

### 集成与实测

- **复用同一条管线，零重复编码。** `ThymeLutLibrary` 先读取 APK 资产清单，把内置项排在未改动的私有 `files/luts/` 用户库之前。内置读取同样走 16 表上限的 LRU `readCubeCached`、`renderLutStripPreview`、`CUBE_AGSL` GPU 预览及 `nativeBakeCube` / `nativeBakeCubeGrain`，因此 0–100% 强度、融合 O(1) 颗粒与 JPEG 烘焙自动可用，没有第二套编码器。缓存未命中时校验资产长度与 SHA-256。`builtin_*` 为保留前缀，重命名、收藏、移动/重排与删除均被拒绝；用户导入、编辑、排序、删除行为不变。预设 JSON 的 `activeLutId` 沿用既有恢复校验：存在的 `builtin_*` id 正常恢复，缺失/未知 id 回退 `off`。
- **顺序与界面。** 展开滤镜条顺序为 **原图 → 8 款内置矩阵 → 8 支光谱胶片 → 用户 `.cube`**，短标签 `Provia / Velvia / 400H / C200 / Portra / 250D / Gold / 500T`。`SettingsLookPage` 新增紧凑四列卡 **「光谱胶片预设 · spektrafilm · CC BY-SA 4.0」**，卡内写明作者、来源仓库与许可，点击即可选中，强度、颗粒、JPEG 烘焙仍由原有控件管理。
- **离线色调对比。** 对合成 ColorChecker 24、宇航员肤色、户外建筑/蓝天与咖啡桌面四类标准 sRGB 图逐一渲染：Provia 中性；Velvia 比 Provia 明显更饱和、蓝色更深；Pro 400H 更清透偏青绿；Portra/Gold 肤色与金黄更暖；Vision3 250D 更暗、带电影青暖调。八支在 ColorChecker 上均为 **0 真黑裁切 / 0 高光白裁切**，真实照片无高光白裁切；Vision3 暗部趾部会压暗部分本就接近纯黑的背景，这是低键胶片响应而非反转错误。对比板在证据 `crops/`。
- **构建与真机检查。** 最终正式包由 `clean assembleRelease --console=plain` 生成（R8、资源收缩、`lintVitalRelease`、`buildThymeSof3 -O3`），**6,198,023 bytes**，SHA-256 `3670881fb9b2efb9e74c9650bf8cc98400dba1c9a9b198d64e788c4edbb8e644`。Release 单 `classes.dex` **3,205,120 bytes**、16,477 strings，调试标记 **0**、生产标记 **45**、`nativeDebugProp` 恰 **1** 处；`lib/arm64-v8a/libthyme_sof3.so` **89,488 bytes**，SHA-256 `d49490fd534daaff511a3551f39cd88cb6b60c9059b65a317dc9cbae882db76c`。八支 cube、manifest、license 与源文件逐字节一致（license `7a492239…f6b7e3`）。内置载入 **8/8**、严格解析/LRU/只读拒绝通过，缓存 **24/24**、颗粒 **17/17**；LUT **34/35**，唯一未过仍是缺少旧版 fixture。
- **最终颗粒与 QuickReview 证明。** Debug Mi 10S 实拍及维护者确认的 100% 对比板存于 `v130_grain_simplex_fix`：强/粗、强/细、弱/粗 `jpeg_only`，以及 DNG+配对 JPEG、BIN3 SOF3 Linear DNG。常规 DNG RAW16 payload **217,153,536 bytes**（SHA-256 `7dc28d82…e14668a`，零采样 **0**，最大 **1023**），IFD0 为未调色的 **197,250-byte** `yuv_fast` 1504×1128 预览；27,154,903-byte 配对 JPEG 才携带强/粗颗粒。BIN 3×3 + SOF3 快检真实显示 `RGB16 chunky · SOF3 ON · 1.40× · 省 28.4%`、`LINEAR DNG · 51.79 MB · 1.40× storage` 与 `来源 paired_jpeg_fallback · 配对 JPEG 缩放预览 1128×1504`，不再黑框。Linear DNG **51,786,690 bytes**，4010×3008 RGB16，compression 7、photometric 34892、192 tiles / payload 51,783,602 bytes；配对 JPEG 29,296,939 bytes。

## 架构

| 层 | 主要路径 | 职责 |
|---|---|---|
| **宿主与入口** | `app/src/main/AndroidManifest.xml`，`ComposeCameraActivity.java` | 导出的竖屏启动器 `app.thyme108.compose`；Camera2 预览之上的透明原生 Compose 视图；Java 开屏视图；生命周期、陀螺仪与审阅宿主。 |
| **相机引擎** | `app.camprobe.LegacyActivity`，`ThymeExposureController`，`ThymeB2Bridge`，`ThymeDngWriter`，`ThymeDngMetadata`，`ThymeRawStats`，`ThymeSof3`，`ThymeLinearRaw`，`ThymeWbCalib`，`ThymeLsc` | 预览与静态拍摄、手动/自动曝光监督、受保护的 sysfs 监督器、RAW 桥接、DNG 封装、校准、原生编解码器与诊断。 |
| **稳定的 Java 契约** | `app/src/main/java/app/thyme108/compose/bridge/CameraBridge.java`，`NativeCameraBridge.java` | 48 个方法的纯 Java 相机契约，及其 193 个键的 `poll()` 快照兼容面。Kotlin UI 观察该契约，而不直接拥有 Camera2。 |
| **Compose UI 与状态** | `app/src/main/kotlin/app/thyme108/compose/`（`CameraShellHost`，`bridge/CameraState`，`ui/camera`，`ui/settings`，`ui/review`，`ui/theme`） | Material 3 Expressive 相机界面、参数标尺、叠加层、抽屉、实时滤镜条、三页设置（相机/专业/滤镜预设）、Quick Review、六套主题与动效。`CameraState` 是 `CameraBridge.poll()` 的只读类型化视图。 |
| **原生编解码器** | `app/src/main/jni/sof3_jni.c`，`sof3_k2_core.h`，`linear_raw_jni.c` | 由 Gradle 任务 `buildThymeSof3` 在构建时编译进 `libthyme_sof3.so`；SOF3 tile 编码器、LinearRaw 流式分箱/堆叠/HDR 及 RAW 分析。不追踪预构建 `.so`。 |
| **Release 防护约束** | `app/build.gradle.kts`，`app/proguard-rules.pro`，`res/raw/keep.xml`，`res/xml/network_security_config.xml` | 版本、可选外部签名、R8 代码/资源缩减、JNI/反射 keep 规则、动态开屏资源保留规则，以及仅限回环的明文策略。 |

设计 token 遵循同一体系：使用真实 400/700 字重的衬线 `FontFamily.Serif` 字体、用于变化数值的 `tabularNums()`、六套深色调色板，以及共享的慢速空间／效果弹簧动效参数。冷启动开屏刻意作为独立的 Java `View` 轨道，不占用 Compose 动效方案。

## Beta 版能做什么

**RAW 是产品的核心，其余部分则是围绕它构建的完整相机界面。** 下表把每个主要功能组对应到它的真实截图。一张截图只展示一个真实 UI 状态，因此未必呈现说明中提到的每个可选设置。

| 领域 | 能力 | 参见 |
|---|---|---|
| **冷启动开屏** | 独立 Java 开屏：相机光圈 `raw` 徽标淡入，斜体衬线 `Thyme` 字标在笔刷遮罩下逐字显现，徽标缩小并飞向落地后的字标完成对齐，随后在可见且已恢复前台时运行克制的 FlowingPlate 流光。开屏速度可调；正常流光不是 DEBUG 钩子。 | `00` |
| **主取景器** | 原生 Compose 之下的实时 Camera2 预览：顶部闪光灯/测光/菜单控制、取景参考线与中心准星、RAW/WAVEFORM/水平仪反馈、底部五个参数槽（`WB`、`F`、`S`、`ISO`、`EV`）、M/A 模式、带双层紧贴光晕的平面快门环，以及底部 `Thyme` 签名。适用时双击可重置参数槽；全手动曝光下 EV 为只读。 | `01`, `05`, `06` |
| **闪光与测光** | 四档闪光 UI 模式——关闭、自动、单次静态闪光、手电常亮——通过左上角图标循环切换。三档测光模式——平均、中心重点、点测——在顶部中央控制中采用不同准星图样。 | `01`（一个实时状态） |
| **电子水平仪** | 可选双轴横滚/俯仰水平仪，由真实设备旋转传感器驱动。精密光学风格带圆形刻度/角括号，或极简地平线风格；接近水平时柔和变色锁定。最终 Release 使用实时 R/P 读数测试，而非注入倾斜。 | `01` |
| **常用工具页** | 分页抽屉提供设置、**六档参考线**（关闭、三分、黄金比例、对角、中心十字、九宫+十字）、定时连拍与 AEB 设置、输出模式循环、峰值对焦和过曝斑马纹。定时连拍提供 3/5/10/∞ 张、0/3/5/10/30 s 间隔；AEB 提供 3/5 张、±0.5/±1/±2 EV。可见卡片是配置界面；Phase 5A 最终视频并不声称实际运行过所有已配置的拍摄模式。 | `02`, `03` |
| **快捷工具页** | 从常用页轻扫或点击切换到快捷页，一键使用电子水平仪、MF 放大镜、假色、波形图、SOF3 无损、LSC 校正、防抖提醒、关背光 Root 与限流充 Root。仅 JPEG 时会自动禁用仅 DNG 条目。 | `04` |
| **曝光监看** | 六区 Rec.709 假色曝光 IRE 图例，其位置适配四个阅读方向；另有带 0/25/50/75/100% IRE 刻度的实时亮度波形卡。二者都能与水平仪、MF 放大镜同屏共享取景器。假色会暂时让位于斑马纹；峰值对焦图层始终位于最上层。 | `01`, `05` |
| **手动对焦工具** | 拖动 `F` 标尺可显示 **3.33× 表观中心放大镜**，画面取自受租约保护的预览 ROI，松手后不久收回——它是观察辅助，不会裁切所保存的 RAW。全宽对焦标尺估算景深；在无穷远处，截图状态显示琥珀色菱形及内联说明 `景深 3.21m–∞ · ◆超焦距3.21m · 估CoC≈0.0083mm`。DOF 是光学估算，并非对场景的测量。 | `05`, `06` |
| **计算 RAW 面板** | 原位形变展开 OFF / BIN / STACK / HDR，BIN 系数 2×2·27MP 或 3×3·12MP，以及堆叠帧数。这是上文原生 LinearRaw 的入口。最终 Release 实测：BIN 2×2；STACK3/HDR 未重拍。 | `02` |
| **Quick Review** | 原生 Compose 叠层从真实缩略图矩形形变至全屏，提供 FIT 预览、加载状态，随后在全分辨率 JPEG 上进行 100% 区域检查与平移。三种随输出模式变化的信息卡、联动删除，以及可选的 **用 SpektraLab 冲洗**：以 `ACTION_VIEW` + `content://` + 只读授权传送真实 DNG；仅 JPEG 时显示置灰的仅 DNG 提示。 | `07`, `08`, `10`, `12` |
| **外观与三页设置** | 三页签：相机设置 / 专业控制 / 滤镜预设。六套深色调色板——**Iris 鸢尾、Lagoon 潮汐、Graphite 石墨、Pine 松针、Ember 赤陶、Blueprint 蓝图**——为整套 UI 重新着色。动效提供 `expressive ↔ standard` 节奏与 `fast / medium / slow` 速度；开屏速度单独设置。 | `09`, `14` |
| **专业控制** | Blueprint 主题的 Pro 页面包括画幅标记、假色/波形图、预览 Look（黑白、暖调/冷调胶片、哑光、受支持 API 上的自定义 3D LUT；仅预览）、可选 DNG Look 元数据、校准手动 WB + 灰卡采样、AWB-L、AE-L、独立测光、最低快门、半自动 ETTR 高光保护、陀螺仪防抖提醒、三脚架稳态快门、包围对焦和计算 RAW。已实现的控制项并非都在最终 R8 包上逐项重新验收；参见限制。 | `10` |
| **预设与 SAF** | C1–C3 保存具名参数预设。Pro 设置可通过 Android 系统文档选择器将它们导出为严格的 `schemaVersion=1` JSON，并可重新导入。Phase 5A 在重置后往返验证了一个真实 C3；导入参数与导出的 JSON 匹配，且当前相机状态保持不变。备份是普通 JSON，并非经过签名或加密的秘密数据。 | `03`, `10`（入口） |
| **Root 实验室工具** | 仅有两个可选启用的开关：**曝光窗口关背光**与**低温限流充电**。每次开启都需要主题化确认框，说明用途、精确 sysfs 节点和恢复方式；取消/失败则保持 OFF。关闭时无需 UI 确认。 | `11` |
| **陀螺仪辅助** | 可选的防抖提醒仅在启用且处于前台恢复状态时监听 `TYPE_GYROSCOPE`，按快门时间缩放角速度阈值，并在暂停时注销。独立的三脚架稳态快门会等待稳定握持后再触发。Phase 5A 在最终 Release 上验证了注册 → 暂停/注销 → 恢复/回调。未拍摄专门的最终版琥珀色抖动警告照片。 | `01`, `04`（功能磁贴） |

工具中还能看到其他取景辅助：**峰值对焦**（关闭 / 仅 MF / 常开；四种颜色与三档灵敏度）和**过曝斑马纹**（90/95/98% 阈值）。斑马纹明确是 8-bit 预览高光警告，通常会早于真实 RAW 的 1023 裁切触发；最终判断请使用拍后真 RAW 诊断。可选的 2/5/10 s 定时器、音量键快门、触感档位、状态保留持久化以及诊断导出也作为已实现控件存在于设置中；它们并未全部在上文单独展示。

## 截图导览

下方所有图片都是项目的真实拍摄画面，而非模型图。它们以 **480×1040、256 色优化的 PNG** 存放在 [`docs/media/`](docs/media) 中，使文档保持轻量。横幅是单独合成的 1440×460 PNG；其官方 RGBA 封面源图保存在 [`docs/media/camera_raw_s2_final_transparent.png`](docs/media/camera_raw_s2_final_transparent.png)。

<table>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/00_splash_icon.png" width="280" alt="最终 Release 视频 0.95 秒处的画面：黑色背景上的光圈 RAW 徽标和 Thyme 最初几笔手写字迹"><br><strong>00 · 冷启动开屏</strong><br>从最终修复后的 Release 视频 0.95 s 处解码得到的 RAW 徽标与笔刷最初显现的笔画。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/01_home_viewfinder.png" width="280" alt="相机测试图上叠加的主取景器，可见波形图、RAW DNG 徽章、电子水平仪、参数槽、快门光晕与 Thyme 签名"><br><strong>01 · 主取景器</strong><br>实时预览、波形卡、RAW 模式徽章、横滚/俯仰水平仪、五个参数槽与紧贴快门光晕。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/02_raw_compute_panel.png" width="280" alt="展开在取景器上的 RAW 计算面板，显示 OFF BIN STACK HDR 与 BIN 系数选项"><br><strong>02 · 计算 RAW 面板</strong><br>原位展开的面板，含 OFF / BIN / STACK / HDR 及 2×2·27MP / 3×3·12MP 选项。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/03_drawer_common_burst.png" width="280" alt="常用工具抽屉显示定时选项、六个参考线与工具磁贴，以及展开的定时连拍和 AEB 配置"><br><strong>03 · 常用工具与连拍/AEB</strong><br>清晰的磁贴、参考线快捷方式、定时连拍卡、AEB 标签页和 Pro 快捷按钮。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/04_drawer_quick.png" width="280" alt="快捷工具页的九个磁贴，分别对应水平仪、MF 放大镜、假色、波形图、SOF3、LSC、防抖提醒与 Root 工具"><br><strong>04 · 快捷工具页</strong><br>从常用页真实横向轻扫到达；一键进入曝光、对焦与 Root 条目。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/05_false_color_waveform_loupe.png" width="280" alt="取景器同时显示六区假色图例、波形图、3.3 倍对焦放大镜和电子水平仪"><br><strong>05 · 假色、波形与 MF 放大镜</strong><br>曝光监看与 3.33× 对焦放大镜可与水平仪同屏共存。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/06_focus_ruler_hyperfocal.png" width="280" alt="取景器下方的全宽对焦标尺，显示琥珀色景深带、超焦距菱形及说明"><br><strong>06 · 对焦标尺与超焦距标记</strong><br>所示状态下可见琥珀色 DOF 带、内联 ◆，以及估算的超焦距/弥散圈说明。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/07_quick_review_dual_raw.png" width="280" alt="双存 DNG 的 Quick Review FIT 卡片，显示真实 RAW 直方图与文件信息"><br><strong>07 · Quick Review · RAW 卡</strong><br>来自 DNG IFD0 的 FIT 预览、真实 RAW 直方图与诊断，以及配对 JPEG 信息。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/08_quick_review_100_zoom.png" width="280" alt="Quick Review 100% 视图显示镜头测试靶的清晰局部裁切与平移读数"><br><strong>08 · Quick Review · 100% 查验</strong><br>以 1:1 对配对 JPEG 做 BitmapRegionDecoder 区域裁切；拖动可移动区域。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/09_settings_camera_themes.png" width="280" alt="Graphite 主题下的相机设置页，显示六枚调色板色样、开屏速度及全局动效节奏与速度"><br><strong>09 · 相机设置、主题与动效</strong><br>六枚主题色样、独立开屏速度、全局节奏与速度控制。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/10_settings_pro_controls.png" width="280" alt="Blueprint 主题的专业设置页，显示监看与画幅、预览 Look 卡片及多项专业控制"><br><strong>10 · Blueprint 中的专业控制</strong><br>Blueprint 主题 Pro 页面：画幅元数据、假色、波形图、预览 Look，以及下方更多控制项。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/11_root_auth_dialog.png" width="280" alt="Material 确认对话框请求开启 Root 低温限流充电，列出精确 sysfs 节点和恢复行为"><br><strong>11 · Root 授权确认框</strong><br>真实的低温限流充电确认：原因、精确节点、恢复机制与系统授权警告。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/12_output_mode_jpeg_only.png" width="280" alt="仅 JPEG 模式的 Quick Review，显示独立全分辨率 JPEG 信息卡与 JPEG Only 指示"><br><strong>12 · 仅 JPEG 的 Quick Review</strong><br>独立 JPEG 信息卡；明确不存在 RAW、SOF3 与 LSC，100% 解码的正是这张 JPEG。</td>
<td width="50%" align="center" valign="top"><br><br><strong>视频 · 完整工作流程</strong><br><a href="https://github.com/L1daye/Thyme108-RAW/releases">前往 GitHub Releases 页面观看演示 →</a><br><br>该 MP4 是 Release 资产，不提交到 Git。它是最终修复版 R8 构建的 1080×2340 scrcpy 5.2 录屏，全长 89.90 s，为自然可变帧率：请求上限 60 fps，平均约 48.5 fps——不是恒定 60 fps。</td>
</tr>
</table>

**截图的来源——精确到构建版本。** `00_splash_icon.png` 是从最终修复后的 R8 包视频（`2e059f…`，SHA-256 见下文）中解码的一帧，展示资源缩减器 keep 修复后恢复的图标。**`01–12` 拍摄于紧邻其前的 R8 Release 候选 `26f437…`**；该候选的常规相机/设置/审阅 UI 与最终版相同，只是开屏图标资源当时被资源缩减错误移除。它们并非在最终包上逐张重拍；作为替代，最终包独立复查了修复后的开屏、钩子隔离、SOF3、BIN 2×2，以及完整的录制双存/Quick Review 流程。这些截图如实标为候选来源的常规 UI，绝未用较早的 Debug 画面替代。可选的琥珀色陀螺仪警告图未拍摄，因此不包含在内。

## 构建与签名

### 环境要求

- **JDK 17+**。v1.2.0-beta 发布前构建使用 **Eclipse Temurin JDK 21.0.13**。Java/Kotlin 字节码目标为 Java 17。
- **Android SDK**，配置为 **compileSdk 37.1**、`minSdk 29`、`targetSdk 33`。Gradle 会在首次构建时联网解析 AndroidX/Compose 依赖。
- **Android NDK r28+**，并导出为 `ANDROID_NDK_HOME`。验证过的本地 NDK 是 **r28.0.13004108**。任务 `buildThymeSof3` 会调用 NDK 的 `aarch64-linux-android29-clang`，使用 `-O3 -pthread` 与 16 KB 页大小对齐来生成 arm64-v8a 库。
- 工具链版本已固定：Gradle wrapper **9.6.0**、Android Gradle Plugin **9.5.3**（内置 Kotlin；不要应用旧的 `org.jetbrains.kotlin.android` 插件）、Kotlin Compose 插件 **2.5.0**、Compose BOM **2026.12.00**。参见 [`gradle/libs.versions.toml`](gradle/libs.versions.toml) 和 [`app/build.gradle.kts`](app/build.gradle.kts)。
- 实际检验成像路径需要受支持的 **Xiaomi Mi 10S（`thyme`，S5KHMX）**。构建 APK 不需要手机。要获得真正的 108MP RAW，还需要上文的匹配 KernelSU + **Thyme108 B2 Proxy `v0.3-dma-sync-integrity`** 模块。未刷入该模块时，应用可以编译并启动，但无法获得这里所说的真正 108MP RAW DNG。

### 从源码构建

在 Windows PowerShell 中，从本仓库的检出目录开始：

```powershell
git clone https://github.com/L1daye/Thyme108-RAW.git
Set-Location Thyme108-RAW

# Use your own SDK/NDK locations; never commit local.properties.
$env:ANDROID_HOME = "<ANDROID_SDK_DIR>"
$env:ANDROID_NDK_HOME = "<ANDROID_NDK_R28_DIR>"

# Debug: includes the Compose tooling and DEBUG-only diagnostics.
.\gradlew.bat assembleDebug --stacktrace

# Release: R8 minify + resource shrink. Without signing env it stays unsigned.
.\gradlew.bat assembleRelease --stacktrace

# Optional: install the Debug APK on a USB-connected supported phone.
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

成功的 Debug 构建会报告 `BUILD SUCCESSFUL` 并写出 `app/build/outputs/apk/debug/app-debug.apk`；启动后会显示冷启动开屏，随后进入取景器。在原厂硬件上 UI 可以运行，但真正的 RAW 拍摄还额外需要上述设备前提。POSIX 包装脚本等价（`./gradlew assembleDebug --stacktrace`）。`buildThymeSof3` 会在 debug/release JNI 合并任务之前自动运行，也可用 `.\gradlew.bat buildThymeSof3` 单独调用。生成的 native 输出位于 `app/build/generated/jniLibs/arm64-v8a/libthyme_sof3.so`；APK 位于 `app/build/outputs/apk/` 下。Gradle 缓存、APK、`.so` 文件和 `local.properties` 均被忽略，不得提交。

v1.2.0-beta 发布前正式签名构建使用：

```powershell
.\gradlew.bat clean assembleRelease --console=plain
```

构建以退出码 0 完成，R8、资源收缩与 `buildThymeSof3 -O3` 均生效；正式签名 APK 保存在 Git 外。本 Pre-release 未宣称运行托管 CI。

### 正式本地签名（仅环境变量）

没有完整签名环境时，直接 `assembleRelease` 仍回退 unsigned。正式本地签名只从**临时进程环境变量**读取，不读取仓库内属性，不含硬编码 keystore 路径、alias 或密码：

```powershell
# 仅占位符；请将正式 keystore 放在仓库外。
$env:THYME_KEYSTORE_PATH = "<path-to-external-release-jks>"
$env:THYME_KEYSTORE_PASS = "<store-password>"
$env:THYME_KEY_ALIAS = "<key-alias>"
$env:THYME_KEY_PASS = "<key-password>"

.\gradlew.bat clean assembleRelease --stacktrace
```

四个变量齐全时在内存中创建 `officialRelease` 配置并优先使用。v1.2.0-beta 的 Gradle 配置启用 v2/v3；本次发布前实测产物由维护者外部 4096-bit RSA 证书签名并用 `apksigner verify --verbose --print-certs` 核验。旧 `releaseTest` 仅保留作 QA 临时证书通道，不是生产身份。绝不要提交密钥、密码、`local.properties`、APK/AAB 或编译 `.so`。

## 已测得的 Release 证据

### v1.3.0-beta 正式签名发布准备包

当前 Pre-release 为 **`v1.3.0-beta` / versionCode 22**，application id `app.thyme108.compose`。正式本地签名包归档在 Git 之外，是否发布另行决定。

| 项目 | 实测结果 |
|---|---|
| 正式本地签名 APK | **6,198,023 bytes**，SHA-256 `3670881fb9b2efb9e74c9650bf8cc98400dba1c9a9b198d64e788c4edbb8e644`。由源码执行 `clean assembleRelease`，含 R8、资源收缩、`lintVitalRelease` 与 NDK `-O3`，由维护者外部正式 keystore 签名。 |
| 签名之前未签名对照 | 提交 **`0e12df2`** 在正式签名前为 **6,169,351 bytes**，较 `8f2e189` 基线 3,987,212 bytes 增加 **2,182,139 bytes（+54.7284%）**。正式签名块增加 28,672 bytes；签名包较基线增加 **2,210,811 bytes（+55.4475%）**，二者均低于 7 MiB。 |
| 签名 | `apksigner verify --verbose --print-certs`：**Verifies**；v3=true，v2=false，v1=false，v3.1=false，v4=false。`zipalign -c -P 16 -v 4` 通过。单签名者 `CN=L1daye`，RSA **4096-bit**，证书 SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7`，与 v1.2.0-beta 相同。 |
| Badging / 清单 | `aapt2 dump badging`：`app.thyme108.compose`，versionCode 22，versionName `1.3.0-beta`，minSdk 29 / targetSdk 33，compileSdk 37，无 `debuggable`；清单保留 `<queries><package android:name="app.spektralab" /></queries>`。 |
| Release 隔离 | 单 `classes.dex`（**3,205,120 bytes**，16,477 strings）；调试标记 **0 命中**；**45** 项生产标记包含新文案及 SOF3 统计/配对预览字符串；`nativeDebugProp` 恰 **1 处**。 |
| 打包资产与原生库 | 八支 cube、manifest、license 与源文件逐字节一致；许可证 SHA-256 `7a492239d6c6dd419f5ab730e43501bf7c2bcf6465003ca1f89ee62854f6b7e3`。`lib/arm64-v8a/libthyme_sof3.so` **89,488 bytes**，SHA-256 `d49490fd534daaff511a3551f39cd88cb6b60c9059b65a317dc9cbae882db76c`（新 Simplex 内核）。 |
| QuickReview 保护与 Linear DNG 修复 | 既有 SpektraLab 三态保护保持（`bin3+SOF3` 直接拉起、CFA 警告/取消/确认、JPEG-only 置灰）。新真机 BIN 3×3 + SOF3 显示真实 `SOF3 ON · 1.40× · 省 28.4%` / `1.40× storage` 与可见配对 JPEG FIT 回退 `previewStatus=paired_jpeg_fallback`；SOF3 原始 tile 为 compression 7、photometric 34892 且无 JPEG strip，不再出现黑框“内嵌预览不可用 (comp=7)”。 |
| 正式包冷启动冒烟 | 置顶授权后卸载 Debug、安装新正式包；设备回取 base APK 与归档 SHA-256 `3670881fb9b2efb9e74c9650bf8cc98400dba1c9a9b198d64e788c4edbb8e644` 一致。最终 clean 冷启动 `LaunchState: COLD`、TotalTime **319 ms**、`CAMERA_OPENED dt_ms=25`、`CAMERA_PREVIEW_READY configureMs=193 totalOpenMs=221 recoveryAttempts=0`，实时取景截图已保存。正式包冒烟 crash buffer 空/项目命中0；该次冒烟 tombstones **64/64 哈希一致**，SELinux `Enforcing`。此前 Debug 测试期（含重启）有无关系统 `aapt` 刷新 `tombstone_19`、无关 `com.google.android.configupdater` FATAL 进入 crash buffer；无 Thyme108 崩溃。现 UID **10494**；RAW 使用前需在 KernelSU Manager 重新授予正式包 `su`。 |

### 历史记录：v1.2.0-beta 发布前正式包

以下为上一版正式签名包的实测记录，保留作历史证据，不代表当前包。

| 项目 | 实测结果 |
|---|---|
| 正式本地签名 APK | **3,998,136 bytes**，SHA-256 `f3c0744968415f64cda2160709cd191dcf3ed51a8f7fa0fbf85d2a87f6e2fa7e`。由源码执行 `clean assembleRelease`，含 R8、资源收缩与 NDK `-O3`，由外部正式 keystore 签名；文件保存在 Git 外。 |
| 签名 | `apksigner verify --verbose --print-certs`：**Verifies**，v3=true，v2=false，v1=false，v3.1/v4=false；单签名者 `CN=L1daye`，RSA 4096-bit，证书 SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7`。`zipalign -c -P 16 -v 4` 通过。 |
| Badging | `app.thyme108.compose`，versionCode 21，versionName `1.2.0-beta`，minSdk 29 / targetSdk 33，无 `debuggable`。 |
| Release 隔离 | 单 `classes.dex`；`V110DebugHarness`、各 suite 方法、`debug.thyme`、MCP bridge/job、SOF3 调试 latch 在 Release DEX 均 0 命中；既有未引用 JNI 名 `nativeDebugProp` 按 keep 规则保留 1 处。 |
| v1.1 JPEG 烘焙 | 真机 108MP Java 堆增量 **5.035–8.805 MB**，原生变换+JPEG 编码约 **2.84–4.06 s**；烘焙后 DNG RAW16 payload 与保留 RAW16 临时文件逐字节相同，IFD0 预览未调色。 |
| v1.2 mono108 | 五份真机 DNG；原生工作集 **18,701,888 bytes**；未压缩合成 2.63 s，SOF3 合成+编码 4.04–5.88 s，堆增量 3.49–10.09 MB；payload 省 **33.19%–35.98%**；LibRaw 全部单通道，darktable 5/5。 |
| 最终小修与启动冒烟 | mono108 系统 Toast 缩短为 `计算 RAW · 黑白 · 108MP`，完整声明仍在面板/设置/snapshot；瞬时 `PreviewHint` 跟随四向最短路径旋转。经授权卸载 Debug 后，该正式签名 APK 已在 Mi 10S 实机安装并冷启动到 Compose 实时取景器，日志 `CAMERA_PREVIEW_READY`（recoveryAttempts=0），近期 crash buffer 无命中；本次未在最终包上重拍四向。 |

### 历史基线：v1.0.0-beta（versionCode 18）

以下 Phase 5A 证据保留为历史实测，不代表 v1.2 正式包重新逐项测试。

Phase 5A 验收在 **`v1.0.0-beta` / versionCode 18**、application id `app.thyme108.compose` 上执行。以下列出关键实测事实，便于审计本 README 中的声明，并同时标明其限制。

| 项目 | 实测结果 |
|---|---|
| 最终 R8 Release 验证 APK | **3,847,944 bytes (3.85 MB)**，SHA-256 `2e059f644ef369767594d4668a546779ffa80e338af13152899ae8cee5bdee09`；APK 内的 arm64 `libthyme_sof3.so` 为 66,392 bytes。这是使用临时测试证书签名的 QA 产物，保存在 Git 之外。 |
| 同轮 Debug APK | 68,624,058 bytes (68.6 MB)。R8 Release 减少 **64,776,114 bytes — 缩小 94.39%**；Debug 是 Release 的 17.83×。 |
| Release 隔离 | 启用 R8 + 资源缩减。仅 DEBUG 的桥接文件/命令、叠加层注入、fake level、Root 测试属性、SOF3 故障锁存与 MCP 启动均被编译剔除。最终 Release 上的运行态探针确认它们不会响应。`keep.xml` 保留动态加载的开屏 drawable。 |
| 网络策略 | 默认禁用明文；仅允许精确回环地址 `127.0.0.1` 与 `localhost`，不含子域。Debug MCP 桥仅限回环，在 Release 中拒绝启动。 |
| 最终 R8 SOF3 拍摄 | DNG **96,705,103 bytes**，载荷 96,689,487，**2.2459× / 节省 55.47%**，线程 6，fallback none。 |
| 最终 R8 LinearRaw 拍摄 | BIN 2×2 **6016×4512 RGB16 Linear DNG，162,866,704 bytes**，载荷 162,865,152，`k=64`，单帧，计算 ≈1.76 s，累积器已释放。此处只重拍了 BIN 2×2；STACK3/HDR 未重拍。 |
| 最终 R8 双存 | 真实配对拍摄产生了 **217,301,072-byte DNG** 和 **23,352,067-byte JPEG**。Quick Review 从缩略图打开，加载 100%（1000×1241 px 区域）并返回取景器；该次录制中 Fatal/ANR 为零。 |
| 30 秒 Release 静置观测 | 单核归一化 CPU **84.3%**，1,488 帧中有 **82 个 janky（5.51%）**，p50/p90/p95/p99 为 **11/15/16/19 ms**，平均交付 **49.60 FPS**，完成的 GC 行数为零；电池 40.0→40.0 °C。归档的 Debug v0.5.6 同脚本基线：CPU 98.47%，janky 11.37%，p95 20 ms，43.44 FPS，电池 36.2 °C。这是不同构建间的观测对比，**不是同一提交的受控 A/B**；Release 运行时初始温度更高。 |

演示视频：[`Thyme108-RAW-v1.0.0-beta-demo.mp4`](https://github.com/L1daye/Thyme108-RAW/releases) 托管在 **GitHub Releases 页面**，不在 Git 中。它是 1080×2340 H.264，89.90 s，4,364 帧，无音轨，31.3 MB。录制时对 scrcpy 5.2 请求了 `--max-fps=60`；手机实际输出是自然可变帧率，平均 **≈48.5 fps**，因此本项目不称其为恒定 60 fps。没有为了制造达标假象而插帧或复制重复帧。签名 APK 与必需的 KernelSU 模块是单独的 Release 资产，不属于 Git 追踪文件。

## 设备范围与 Beta 限制

- **仅限一款手机。** Xiaomi Mi 10S（`thyme`，S5KHMX）是唯一目标。传感器校准表、GRBG 相位、B2 remosaic 交接、RAW16 尺寸和 root 节点名称都与硬件绑定。`minSdk 29` 只是构建清单事实，并非对其他 Android 手机的兼容性承诺。受测设备运行 Android 13。
- **Beta 品质。** `v1.2.0-beta` 是 Pre-release。在稳定版之前，API、文件格式和设置可能改变；尚无公开发布的稳定版或迁移保证。
- **RAW 环境必须刷入模块。** 真正的 108MP DNG 需要 KernelSU，加上已启用的 **Thyme108 B2 Proxy `v0.3-dma-sync-integrity`** 模块，以及为已安装应用 UID 授予的超级用户请求。使用新签名证书重新安装会改变该 UID，因此您可能需要在 KernelSU Manager 中再次授权。本仓库既不包含 root 安装器，也不包含模块二进制。缺少模块/授权时应用会回退到普通 JPEG；在未修改或未安装模块的手机上，不得把它呈现为 RAW 拍摄。
- **Root 开关可选且范围很窄。** 只有两个功能开关会调用 Root：曝光窗口关背光与低温限流充电。二者默认关闭且需要确认。其保护措施见下文。这项“仅两个可选开关”的说明并不取消上文的 B2 前提。
- **覆盖范围是明确的。** 最终 R8 包重新验证了完整开屏、钩子隔离、SOF3、BIN 2×2、真实双存/Quick Review 以及整段录制演示。更广泛的交互覆盖（三种模式、LSC 配合 SOF3、主题/动效、Root 授权、SAF 往返、对焦放大镜、假色、测光叠加层）主要来自修复开屏资源 keep 之前的 R8 候选。正因如此，`01–12` 截图标为候选构建。没有任何说法称最终包重跑过每一个较早的子测试。
- **未在 Release 中实测的项目。** STACK 3/5 帧与三曝光 HDR 未在 Release 验证中重拍，因为未确认固定三脚架。BIN 2×2 已实测；3×3、包围对焦、每条自定义 LUT 分支以及每种可能的旧版预设/恶意输入，没有在最终包上逐项重新认证。可选琥珀色陀螺仪警告图未拍摄。
- **RAW 计算不保证画质。** Linear DNG 各模式以空间分辨率或采集时间换取不同的 RGB16 输出。它们是工具，并不声称某种算法适合所有场景。性能数字来自对一台已预热手机、单个时间窗口的观测，不是通用的电池或热工保证。
- **发布二进制留在 Git 之外。** 归档的 Phase 5A QA APK 使用了一次性本地证书。正式发行签名的 APK 使用维护者的外部密钥另行构建/交付，并在发布前验证。签名 APK、可刷入模块 ZIP 和 31 MB MP4 都不被追踪；它们属于 GitHub Release 资产，校验和记录在 `SHA256SUMS.txt`。
- **mono108 证据边界。** Neutral、Red、Green 各自完成真机实拍；Yellow、Orange 已在同一加权合成路径实现，但**未各自单拍**。红/绿 ROI 数字来自不同顺序帧经同帧墙面 ROI 归一化，不是认证灰卡或绝对色度测量。SOF3 与未压缩 neutral 标板也是两次独立拍摄，不声称同帧 bit-exact 编解码比较。
- **mono108 不是硬件黑白传感器。** 它由 Bayer CFA 在线性域合成单通道；普通 CFA DNG 路径不变，27MP/12MP BIN、STACK、HDR 仍是彩色三通道 RGB16 LinearRaw。
- **滤镜覆盖与 Pre-release。** v1.1 JPEG 烘焙实测覆盖真机 108MP 暖调、自定义 LUT、黑白与故障回退，不代表最终 v1.2 包逐一认证所有 LUT/旧预设；新增可选 `rawMonoFilter` 后未单独重跑 C1–C3 导入导出交互。正式签名包已通过安装与启动/取景预览冒烟；更完整的上手体验与是否 push/tag/发布仍由维护者决定。

## 安全与隐私

- **本地优先的相机。** 拍摄首先写入设备的 MediaStore/私有工作存储，用于处理与 Quick Review。项目不包含分析 SDK、广告 SDK、云账户或上传服务。可选的个人 EXIF（作者、版权、GPS）默认关闭，仅在明确启用并填写后才添加。
- **没有一刀切的明文放行。** [`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml) 全局设置 `cleartextTrafficPermitted=false`，仅对精确的 `127.0.0.1` / `localhost` 允许明文，且 `includeSubdomains=false`。唯一的 HTTP-JSON 桥是仅用于 DEBUG 的诊断功能，严格绑定 `127.0.0.1`；其启动代码已从 Release 编译剔除，且 `start()` 会独立拒绝非 DEBUG 构建。
- **Git 中没有秘密或专有二进制。** 签名密钥、keystore、APK、编译后的 `.so`、拍摄文件和 MP4 都属于版本控制之外。应用的原生库由已提交的 C 源码构建。`ThymeB2Bridge` 仅在哈希检查通过后通过 `su` 与设备已安装的厂商环境通信，从不修改厂商文件。必需的 B2 代理模块是单独托管的 Release 资产，不属于应用的 Git 源码。
- **Root 实验室功能 1——曝光期间关闭背光。** 默认 OFF。用户确认且 Root 探测成功后，应用保存原始亮度，并只在拍摄/曝光窗口内把 `0` 写入 `/sys/class/backlight/panel0-backlight/brightness`，以减少传感器暗电流/漏光与发热。触摸、再次按快门/取消、拍摄或序列完成、切后台、退出、关闭功能或有界看门狗触发时，都会恢复原始值；读写/回读失败则回滚并保持开关 OFF。Phase 5A 真实 Root 窗口回读亮度为 `0`，拍摄后恢复原始 `596 / 2047`。
- **Root 实验室功能 2——低温限流充电。** 默认 OFF。明确确认后，应用保存 `/sys/class/qcom-battery/restrict_chg` 的先前状态（基线 `0`），验证 `su -c id`，写入 `1` 并回读。它仅在开关启用且应用位于前台时保持；关闭开关、切后台、息屏、退出或看门狗触发时恢复原值。失败、超时，或发现节点已被其他程序修改时，开关保持 OFF 并给出原因。它限制充电电流，不是 0 mA 旁路。对话框与恢复说明见截图 `11`。
- **应用不修改厂商文件/allowlist。** 项目的 Android 代码从不写入厂商库或 KernelSU allowlist 条目。两个实验室开关的 Root 权限仅在同意后检查；完整 RAW 拍摄还依赖单独安装的 B2 模块及其应用专属超级用户授权。

## 参与贡献

欢迎通过[目标仓库](https://github.com/L1daye/Thyme108-RAW)提交 Issue 和聚焦的 pull request。由于本 Beta 与单一传感器及厂商环境紧密耦合，有用的缺陷报告应包含手机型号、构建指纹/Android 版本、应用 versionName 与 versionCode、输出是 DNG/双存/JPEG、精确复现步骤、预期与实际结果，以及相关 logcat 行。发布日志或图像前，请移除个人路径、序列号、拍摄元数据及其他隐私信息。

请让改动保持对设备诚实且可审查：保留 `app.camprobe` 的 JNI 兼容名称、CameraBridge/CameraState 快照契约、GRBG 处理、色彩校准以及现有失败回滚，除非改动明确给出理由并经过测试。不要附带 APK、编译后的原生二进制、keystore 文件、专有厂商库、大型视频或无关个人拍摄。尽可能运行可用的 Gradle 构建（至少 Debug；修改缩减或 JNI 时还要跑 Release），并说明哪些是在真实硬件上验证、哪些仅编译通过。对于安全敏感问题，请避免先在公开 Issue 中披露可利用细节或私有设备数据；若 GitHub 为目标仓库提供私有报告渠道，请使用该渠道。

## 许可证与署名

- **项目许可证：** [GNU General Public License v3.0](LICENSE)（GPL-3.0）。完整许可证文本位于 [`LICENSE`](LICENSE)。源码与再分发必须遵守其条款；本 Beta 不提供任何担保。
- **版权与美术作品：** Copyright (C) 2026 **L1daye (@L1daye)**。启动器前景图、自适应图标各密度版本、`ic_thyme_splash.png`、官方 RGBA 封面美术作品及派生横幅均为项目美术作品，按 [`NOTICE`](NOTICE) 中记录的署名随本仓库发布。冷启动图标由 `app/src/main/res/raw/keep.xml` 保留；原始 RGBA 封面源图位于 [`docs/media/camera_raw_s2_final_transparent.png`](docs/media/camera_raw_s2_final_transparent.png)。
- **第三方软件：** Jetpack Compose、Material 3 / AndroidX、Kotlin 与 Gradle 依据 Apache License 2.0 在 [`NOTICE`](NOTICE) 中署名。它们仍受各自许可证约束；本项目的 GPL 声明不会替代这些许可证。本 Git 仓库不捆绑第三方源码，也不包含 Xiaomi 专有 remosaic 库。单独托管的 KernelSU 模块包含 RAW 拍摄所需的设备专用运行时组件，不属于应用源码。
- **spektrafilm 光谱 LUT 包（CC BY-SA 4.0）：** `app/src/main/assets/luts/builtin_*.cube` 八支文件是 **Andrea Volpato** 的 spektrafilm 胶片档案/LUT 输出的直接衍生作品，来源 [github.com/andreavolpato/spektrafilm](https://github.com/andreavolpato/spektrafilm)，commit `3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`，许可证 **Creative Commons Attribution-ShareAlike 4.0 International**。上游许可证原文见 [`LICENSE-SPEKTRAFILM.txt`](LICENSE-SPEKTRAFILM.txt)；署名、烘焙参数与修改记录见 [`NOTICE`](NOTICE)、资产清单及设置第三页。该资产包保持 CC BY-SA 4.0，本项目原创代码与美术仍为 GPL-3.0。
- **发布历史：** 有关可追溯至 commit 的 `v1.0.0-beta` 变更、实测打包/性能结果与 Pre-release 注意事项，请参见 [`RELEASE_NOTES.md`](RELEASE_NOTES.md)。有关源码快照、单独托管的演示视频、已签名 APK 及必需的 **Thyme108 B2 Proxy v0.3** KernelSU 模块资产，请参见 [GitHub Releases 页面](https://github.com/L1daye/Thyme108-RAW/releases)。
