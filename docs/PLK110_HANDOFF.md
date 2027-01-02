# 一加 15 · OmniCam Opus 交接

## 当前交接状态

- **维护主线：** `OmniCam-Opus-Oss` 的 `ci/plk110-ota301`。Muse 仅作实现对照；先核对固件、相机版本、实际挂载和启用的钩子，修正落在 OSS，不改 `main`。
- **最新真机基线：beta17（546，`35aa69b`）。** [CI #53113967131](https://github.com/lhl891255646-max/OmniCam-Opus-Oss/actions/runs/53113967131) 通过；KSU ZIP 完整性、内外 APK 一致性及 GR feature 表离线重建已核验。不要刷外层交付 ZIP；遇到安装签名不符先看 `install.log`，不卸载、不清数据。
- **已验证：** 后置 GR 能进入；闪光、对焦框和 EV 控件通过；beta16 取景滤镜通过。4:3 高清试档可持续输出 `1920×1440` YUV，但未确认画质改善。beta17 仅补默认 `off` 的手动 ISO／快门开关，不改变 Auto 测光目标。
- **仍待解决：** beta17 用户反馈 GR 快门仍无成片，强光下预览偏亮、偏饱和。没有对应的新快门／曝光日志，不能把 beta12 的触发原因直接认作 beta17 已复现，也无法判断 JPEG 是否过曝。

## 接手顺序：先快门，再分离测光与渲染

### 1. GR 快门：在静态请求提交前查预览决策

- beta12 真机记录 `camera=0 result=false apsAllow=true apsCamera=-1`；触摸和 `CMD_PRE_CAPTURE` 已到达，但原厂 `.410` 的 `BaseMode.k8()` 未通过，静态拍摄请求未提交。`apsAllow=true` 在禁止字段缺失时也可能出现，不代表 APS 已返回完整决定。应用期望 ID `0`、APS 后置配置索引 `@0` 和 Camera2 设备 ID `2` 是不同口径。
- APK／SDK 字节码确认：`APSClient.fillDecisionResult` 只在返回 `previewdecision_cameraid` 时赋值，缺失可保留默认 `-1`；`ConsumerImpl` 优先使用帧内决策，仅在它为空时使用缓存，部分仅 HAL 元数据的回调没有 APS 决策；`PreviewResultHelper` 再转发到应用的 `PREVIEW_RESULT_CAMERA_ID`。因此当前探针只能证明应用端拿到无效 ID，不能确定是 APS 未产出、选源问题，还是转发缺失。
- **优先只读验证：** 用当前 OSS 在后置 1×、4:3、AF、关闭 Snap／闪光／Live Photo 的条件下复现一次，记录 `GrShutterTrace`。扩展诊断时按同一会话和帧身份对齐：实际 `mode@id` 查表、APS 原始决策是否带 ID、帧内与缓存分别是什么、最终应用读到什么；拿同机能拍的大师和机主确认能拍的 Muse 版本作对照。不要拼接不同会话的结果，不硬填 ID，不绕过检查。通过标准是静态请求提交、实际生成 JPEG，不是有预拍或回调。

### 2. GR 取景偏亮：不是 README 的大师色彩“基准模式”

- README 讲的是大师渲染的亮度偏移，不是传感器测光目标；已核对 beta17 实际 APK 入口，未注册 `MasterColor`，该设置不参与后置 GR 曝光。
- beta16 同目标回执：普通拍照 **ISO 1843／19.997 ms**（`ON_AUTO_FLASH`），GR **ISO 4641／5.163 ms**（`ON`）；两边 EV 0、AE 未锁且收敛。GR 为高 ISO、短曝光，`ISO×时间` 比值约 0.65，只是粗略代理，不是屏幕亮度或高光削顶证据。现有探针不覆盖大师或完整 AE 帧率信息。
- **下一轮对照：** 固定场景、物理镜头、构图和照明，三种模式都关闪光，记录普通拍照／大师 Auto／GR Auto 的 AE 模式、EV、测光区域、实际 ISO／快门和帧率范围。SDK 可按相机类型、会话模式与尺寸选 AE 帧率范围，同尺寸不保证同策略。再固定 ISO、快门、白平衡，比对 GR STD 的原厂与供体预览 LUT；此前 36 个对应表中有 32 个内容不同，但尚未证明差异方向。先确定是测光选档还是渲染，再改对应一层，不先加全局负 EV。

### 3. Muse 对照与移植边界

- [Muse 1.2.9 `fd66aaf`](https://github.com/lhl891255646-max/OmniCam-Muse/blob/fd66aaf/OTA_301_NOTES.md) 与 OSS beta17 的 `.301` unit 配置逐字节相同，两边保留原厂 APS、ISP 和 BasicTone；Muse 文档未确认 `.301` GR 实拍。优先比对实际 4:3、模式切换及闪光／Live Photo 状态，不把旧 `.295` 的 `rear_sat` 防卡改动当作曝光或快门修复。
- SDK 把 `gr_mode` 映射为 APS `grmode`。供体后置 `grmode@0` 与 `master@0` 的拍摄／预览条目相同，但供体没有挂载，不能证明实机 `.301` 缺条目。Muse 1.2.8 的 `gr.effect.params` 补传在静态组包阶段，不解决上游就绪检查。
- **拍完点缩略图闪退单独验收。** `.410` 的模糊过渡有裁剪返回空位图的风险，但 Muse 的 `SeamlessBlurGuard` 针对的是已知前置 POP 症状，不是已证实的 GR 修复。等 GR 能保存 JPEG 后，如点图闪退，先看首次崩溃的进程与栈，再决定要查相机过渡还是相册；不先移植整套钩子。

详见 [适配记录](PLK110_OTA301.md) 与 [验收清单](PLK110_FULL_PORT.md)。本次只更新文档，不改代码或发布新包。

## 历史交付基线（beta11）

- 仓库：`lhl891255646-max/OmniCam-Opus-Oss`；只维护 `ci/plk110-ota301`，不改 `main`、不强推、不向上游提请求。发布以远端提交和对应 CI 产物为准。
- 设备：一加 15 PLK110 / OP60FFL1，`17.0.2.301(CN01)`、Android 17 / API 37；原厂相机 `7.006.410 (60000)`、原厂相册 `17.31.15 (17031015)`。不要套用主线 PMA110 或 Muse 旧 `.295` 的库、符号和全量配置。
- 最后一个功能版本：`0fb05f1`，**beta11（540）**。[GitHub Actions #52265382521](https://github.com/lhl891255646-max/OmniCam-Opus-Oss/actions/runs/52265382521) 成功；CI 归档校验、KSU ZIP 完整性和内外 APK 一致性均通过，安装版本已核实为 540。产物在 `/storage/emulated/0/via/OmniCam-Opus-PLK110-beta11/`。
- 结论：**后置 GR 入口已显示且能进入；预览仅 720×480，快门不可用，未验证成片。** GR 没入口不再是 beta11 的当前故障。

## 版本沿革（远端）

| 版本 / 提交 | 实际改动与结果 |
|---|---|
| beta1 / `8a54184` | `.301` 基线；保留原厂大师、调色盘、拍照胶片风格和移轴；只适配 GR 私有预览 LUT，沿用原厂成片路径；不启用 POP。 |
| beta2 / `ea6b06e` | 相册地点跳地图、大小排序；GR 成片请求参数日志只读，不修改请求。地图已实测，排序待验。 |
| beta3 / `15d6a12` | 相册普通编辑器追加 5 款理光 LUT，保留原厂组和排序。 |
| beta4 / `851c338` | 不再按挂载设备号判断；在相机进程里比对实际 unit 配置摘要和 LUT 标记。`c949c4b` 补只读排障脚本。 |
| beta5 / `c0a26ca` | 设置页删除旧机型 KSU 库探针，改看相机进程报告；相册状态独立。真机见 BusyBox `ps` 枚举失败和包管理服务早期不可用。 |
| beta6 / `b168ce7` | 显式用 Toybox，查询包信息时有界等待，CI 核验 GR unit 配置和 36 个预览 LUT。真机 LUT 可读，但相机及其 `zygote64` 仍读原厂配置。 |
| beta7 / `c5a43b9` | 服务等待 Android 启动完成，逐个校验 zygote 看到的配置。beta8 真机确认相机配置、LUT 均可读；Activity 服务强停相机仍失败，旧缓存未迁移。 |
| beta8 / `9f94a16` | 相册普通编辑器从 5 款扩到 16 款独立 LUT；用户确认新增相册滤镜可见。未向普通拍照加滤镜；不加需要独立引擎的 MonoPan50/Pro 恒等 LUT。 |
| beta9 / `0426bd8` | 资源通过时经 `CameraConfig.getConfigBooleanValue` 开 GR；旧模式缓存无 `gr`，入口仍不显示。 |
| beta10 / `ff4135e` | 按原厂 `ka.a` 定义尝试补后置 GR 行；钩子注册成功，但筛错查询布尔参数，实际显示列表没有被改到。 |
| beta11 / `0fb05f1` | 按 `.410` 的 `qp.d.p("position_headline", true, false)` 补 GR（ID 39），`q(39)` 补内存元数据、已有记录优先；覆盖原厂工厂实际调用的 `CameraConfig.d(String, boolean, boolean)`，GR 焦距表缺省时按本机适配值兜底。启动服务不再强停相机，不写偏好和模式数据库；GR 入口与进入模式真机成立。 |

详细文件、原因和回退见 [适配记录](PLK110_OTA301.md)，未完成项目见 [验收清单](PLK110_FULL_PORT.md)。

## beta11 真机：取景与快门分开排查

| `dumpsys media.camera` 同设备对照 | 后置普通拍照 1× | 后置 GR |
|---|---:|---:|
| 当时持续出帧的 YUV 流 | 1920 × 1440 | 720 × 480 |
| 相机设备 ID | 0 | 2 |
| 会话 operation mode | `0x8001`（32769） | `0x8009`（32777） |

- **预览**：GR 会话活跃，画面持续出帧；480p 是实际流尺寸，不是 LUT 造成的观感。`UnmountedGuard` 确认 unit 配置匹配、LUT 标记可读；`Ota301GrHeadline` 确认入口加入；`RicohGrPort` 记录 LUT 初始化返回 `0`。这些证据不等于渲染或成片通过。顺 `.410` 的 GR 会话设备选择、stream usecase、支持尺寸和最终 `configureStreams` 参数定位哪里选了 720×480；设备 ID 与 operation mode 同时不同，不能从对照结果直接判定责任。
- **快门**：复现时原厂相机进程记录到触摸及 `CMD_PRE_CAPTURE`，7 路 `4096×3072` RAW10 仍无帧，最新帧用途仍是 `PREVIEW`。预拍不等于真正发出静态请求；`set_pre_capture_trigger ... dlsym failed` 也出现于其他时刻，不能单独定因。不要强制点亮按钮或绕过拍摄就绪门。
- **前身 Muse**：[同机 `.410` 适配记录](https://github.com/lhl891255646-max/OmniCam-Muse/blob/ci/plk110-symbols/OTA_301_NOTES.md) 可对照生命周期、风格面板和本机原厂成片。旧 `.295` 的 [`72191ad`](https://github.com/lhl891255646-max/OmniCam-Muse/commit/72191adb821863c16e542171474596ce6e0d68b4) 把 `var_camera` 改成 `rear_sat` 是为了防止进 GR 时取景卡死，**不是提高清晰度**。beta11 已能连续取景，不直接移植这个流改动、全量 feature protobuf、APS 或旧 native 库。配置里缺少 GR 专项键只能作为比对线索，不能直接认定是快门故障。
- **相册独立验收**：地点跳地图、编辑滤镜可见已确认；各款预览、另存和大小排序待验。相册 5 个 `MasterVM.*` 缺失涉及当前未接入的功能，不能认定整套相册不兼容。相机历史符号告警也要按启用功能排查，不能为了移除告警全标可选。

## beta12（541）：先定位快门停止在哪一步

beta12 只加诊断，不改变 beta11 的拍摄行为或预览分辨率。由机主更新后进入后置 GR，等取景稳定，用非私人场景点一次快门并停留几秒，再只读对齐 `GrShutterTrace` 与同一会话的流计数。

- `app.touch`/`app.click`：原厂确实收到事件；`app.click=true` 可能只是把处理留给触摸路径。
- `app.decision`/`app.ready.*`：区分 APS 无结果、不允许拍照、相机 ID 不匹配，以及基类通过但专业模式门控拦截。`stockCode` 可能是前一检查留下的值，不单独定因。
- `app.capture`/`app.queue`/`app.dispatch` 与 `sdk.prepare`：区分事件接管、等待对焦或真正到达 SDK。`sendNow=false` 可能是触下拍摄第一阶段，还在等后续提交。
- `session.submit`/`session.started`/`session.result`/`session.failed`：看是否调用正常会话的 Camera2 拍摄接口、返回序列号或异常、有无元数据回执。再用 RAW10 帧数和 JPEG 验证是否成片；元数据回执不等于有照片。若没有下游日志，要先确认 `probes installed` 和过滤范围。

### beta12 真机结论

后置 GR 触摸事件与 `CMD_PRE_CAPTURE` 已到达。重复记录 `app.decision camera=0 result=false apsAllow=true apsCamera=-1`，随后基类/专业模式就绪检查均拒绝，未到 SDK 提交。`0` 是应用侧逻辑 ID，系统会话的设备 ID `2` 是另一层；APS `-1` 是默认/无效值，不能硬填。待对照同机大师模式的 `grmode`/实际 mode@id 查表、native 结果与帧内/缓存选源，尚不清楚无效值起于哪一层。普通拍照正常，GR 常亮不亮是独立的预览控制问题，不由快门拒绝直接解释。

## 验证、交付与回退

1. 保留 beta11 入口和资源门控。GR 预览与普通后置 1× 单独对照；按上面的诊断流程复现快门。预览、快门和 JPEG 分别验收，一次只改一个已定位的环节。
2. 能正常拍摄后，用同镜头、同曝光和同场景对比默认与黑白的实时取景、原始 JPEG。`GR stock capture effect bytes` 有值只说明请求携带参数，不说明滤镜生效。再回归普通拍照、切回原厂大师/移轴及相册滤镜另存。
3. 功能提交运行 `python3 tools/offline_tests/ota301.py`，CI 再查实际 ZIP，构建通过后自动下载并校验到 `/storage/emulated/0/via/`；仅文档提交不产生新包。正式包与调试包可能签名不同，安装失败先看 `install.log`，不要卸载或清数据。
4. 本机只读。Root 不授权改任何底层分区、`/data/adb/`、SUSFS 或应用数据；仅在工作区处理已复制的文件，不在工作区外写入或执行自建脚本。`via` 仅放获准交付的构建产物。安装、停用、重启和关机由机主决定、亲自执行。只提交代码与脱敏结论，不提交设备 APK、私人日志、照片、数据库或凭证。代码回退用精确提交，不强推；真机故障保留诊断，由机主决定是否停用模块和 LSPosed 作用域，不清相机数据。

## beta13（542）：后置 GR 控制配置与预览 A/B

- **控制配置**：从仓库供体 `gr_mode` 合并闪光、`focus_exposure`、`capture_params` 共 19 条到本机原厂 V1 表（只加后置与模式公共条目，不加前置），保留已有模式和索引。与本机专业模式 18 条相同；闪光菜单保留 GR 自己的规则。`tools/plk110-gr-features.py` 负责重建；`module/plk110-ota.sh` 只在原厂表摘要匹配时挂载。未整体替换供体表、APS、原生库或预览路由。
- **高清试验**：供体、本机 unit 表和旧 Muse 均无可直移的高清档。原厂精确 3:2 先选 `720×480`；`1920×1296` 是本机列出的近似 3:2 候选，不代表 `0x8009` 多流组合能跑。`Ota301GrPreview.java` 在限定后置 GR、逻辑 ID 0、原档 720×480、候选存在且没有 Live Photo 专用尺寸时才试档；「日志 → 理光 GR 实验 → 高清预览」默认关闭。`GrPreviewTrial` 记录 app / SDK 尺寸；保持原有快门诊断，不修 APS `-1`。
- **真机待办**：先确认 APK/模块 542、相机进程可见新 feature 表；高清关闭，后置 1×、AF、Snap Off、ISO/S Auto，分别试常亮、点按框、参数栏 EV 和框旁 EV，并回归普通拍照。再开高清重进 GR，对照实际 YUV 尺寸与持续帧数，看细节、构图、对焦点位和 Photo→GR→Photo；黑屏、卡顿、裁切异常则关高清并重进。若常亮无效，先核对 Camera2 预览请求的 `FLASH_MODE` 和回执，不直接定性为硬件故障。APS 快门、RAW 出流和 JPEG 单独验收。详见 [适配记录](PLK110_OTA301.md)。
