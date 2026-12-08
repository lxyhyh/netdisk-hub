# 坚果云上传与分片协议静态取证

> 任务：T-203 工作 B（分片上传协议证据补齐）
> 基线：`docs/evidence/index-坚果云.md`（T-002b）+ `reverse/nutstore/sources/`（jadx 1.5.7，覆盖率 100.0%）+ `reverse/nutstore/sources-recovered/`（`--single-class` 补出）
> 日期：2026-12-08
> 结论：**A —— 分片协议存在且可复刻**（附两条前置条件，见 §11）

## 0. 边界与读法

本文件只回答工作 B 的六个问题并给出 A/B/C 判定，不含实现。

- 不改 Rust / Kotlin 任何文件，不发送任何真实请求，不登录真实账号。
- 证据只来自三种来源：①`reverse/nutstore/sources/` ②`docs/evidence/index-坚果云.md` ③本机对 APK/dex 的静态解析（baksmali 字节码、aapt）。**没有**参考其他客户端、网页端或第三方 SDK 去「补全」协议。
- 可信度三档：**已验证** = APK 静态代码里确实存在该逻辑；**推测** = 由代码行为推断、无直接证据；**待确认** = 静态无法判定（多为服务端行为）。
- **「已验证」只表示客户端这么写，不表示服务端接受。** 本文件所有协议细节都属于这一类。

路径约定：

- `n/l.java` = `reverse/nutstore/sources-recovered/nutstore/android/n/l.java`（jadx 主产物缺失，由 `--single-class` 补出；字节码已用 baksmali 复核，见 §13）。
- 其余未加前缀的路径都在 `reverse/nutstore/sources/sources/` 下。
- `classes2.dex` 的 smali 反汇编产物在 `/tmp/nts3`（临时目录，不进 Git），命令见 §13.1。

## 1. 六个问题的结论速查

| # | 问题 | 结论 | 可信度 |
|---|---|---|---|
| 1 | 五个分片接口真是死代码吗？ | **不是**。有唯一实现类 `nutstore.android.n.l`（原 `VideoUploadHelper.kt`），从相册备份视频分支调用；无反射 / 无动态代理 / 无字符串常量调用点 | 已验证 |
| 2 | 「从未启用」还是「feature flag 关闭」？ | **都不是**。接口可达，但只在「相册备份 + 视频」分支被调用；入口受两重开关：本地开关 + 账号是否付费用户 | 已验证 |
| 3 | 500 MiB 是客户端硬限还是服务端限制？ | **客户端硬限**（4 处前置检查 + 1 个常量 + 1 处媒体筛选）；服务端是否另有上限 **待确认**（客户端无对应错误码处理） | 客户端：已验证；服务端：待确认 |
| 4 | 超过 500 MiB 官方客户端怎么办？ | 手动上传一律被前置检查拒收；**唯一能上传 >500 MiB 的通道是相册备份视频**（分片，付费功能）；未发现 P2P / 离线下载等其它上传通道 | 已验证（通道）；未发现（其它通道） |
| 5 | `storeBlock` 的 `metrics_name` 真实值？ | **`name`**（`METRICS_NAME = "name"`） | 已验证 |
| 6 | `writeObjectMetaV1` 的 body 有哪些键？ | **7 个**：`objectType` / `operation` / `size` / `hash` / `path` / `compressible` / `blockList` | 已验证（smali + XOR 解密双核对） |

## 2. 问题 1：五个分片接口不是死代码

### 2.1 接口声明（Retrofit）

全部在 `v2/data/remote/api/NutstoreApi.java`：

| 行 | 注解 | 方法签名 |
|---|---|---|
| :11-12 | `@POST("/cmd/checkBlockV1")` | `Call<ResponseBody> checkBlock(@Body HashMap<String,String>)` |
| :14-15 | `@POST("/cmd/checkBlockListV1")` | `Call<ResponseBody> checkBlockList(@Body HashMap<String,String>)` |
| :62-63 | `@POST("/cmd/storeBlockV1")` | `storeBlock(@Query(METRICS_NAME) String, @Body RequestBody)` |
| :65-66 | `@POST("/cmd/storeBlockListV1")` | `storeBlockList(@Query(METRICS_NAME) String, @Body RequestBody)` |
| :68-69 | `@POST("/cmd/writeObjectMetaV1")` | `writeObject(@Query("sndId"), @Query("sndMagic"), @Body HashMap<String,Object>)` |

注意 `writeObject` 的方法名是 `writeObject`，路径才是 `writeObjectMetaV1`——按方法名搜索会漏。

### 2.2 唯一实现类：`n/l.java`（原 `VideoUploadHelper.kt`）

字段（`n/l.java:7-13`）：`J = "VideoUploadHelper"`、`e = Companion`、`E: n/z`（进度回调）、`G: NutstoreApi`、`H: NutstorePath`、`I: File`、`c: n/h`（分片计算器）。

构造器 `n/l.java:15-28`：先 `n/h.D(file)` 建计算器，再 `nutstore.android.v2.g.m2932D()` 拿 `NutstoreApi`。

### 2.3 调用点（全仓唯一）

`v2/ui/albumbackup/AlbumBackupService.java:611`：

```
new nutstore.android.n.l(file, uVar.m2972D(t), new n(this, nutstoreMediaSection)).m2695D();
```

它的前置条件是 `AlbumBackupService.java:591` 的 `if (nutstoreMedia instanceof NutstoreVideo)`；照片走 `:595-598` 的 `nutstore.android.connection.i.D(file, ...)` 普通上传。

### 2.4 反射 / 动态代理排查

| 检查项 | 命令 | 结果 |
|---|---|---|
| 反射三件套 | `grep -rn "Method.invoke\|getDeclaredMethod\|Proxy.newProxyInstance" --include=*.java reverse/nutstore/sources` | 182 处命中；与 `block` / `writeObject` / `NutstoreApi` 交叉 **0 处** |
| 方法名字符串常量 | `grep -rn "\"checkBlock\"\|\"storeBlock\"\|\"writeObjectMeta\"" --include=*.java` | **0 命中** |
| Retrofit 动态构造 | 搜索 `.create(NutstoreApi.class)` | 只有 `ServiceGenerator.java:30` 一处，静态接口 |
| 同族另一个 API 是否被用 | `getNutstoreUploadFileApi` 调用点 | 只有 `v2/g.java:73-75` 的定义，`m2933D()` **0 调用方**（它走的是普通 `/mcmd/uploadFile`，不是分片） |

### 2.5 同时说明：普通上传链路仍然活着

分片不是「取代普通上传」的新通道，两者并存：

- 普通上传：`service/NutstoreTransportService.java:101` → `connection/w.java:502` → `connection/w.java:922` 的 `NSFileEntity`，路径常量 `connection/w.java:23` 的 `Ja = "/mcmd/uploadFile"`，单请求裸字节流。
- 分片上传：只有相册备份视频。

**推翻旧结论**：`docs/evidence/index-坚果云.md` v0.2 写的「五个分片接口全仓无调用点＝未启用的死代码」是错的，原因是当时主产物缺 `n/l.java`（jadx 未产出，靠 `--single-class` 才补出），只看主产物自然搜不到调用点。

## 3. 问题 2：不是 feature flag，而是分支 + 两重开关

| 层 | 证据 | 说明 |
|---|---|---|
| 代码可达性 | `AlbumBackupService.java:591` 的类型分支 | 只要 `NutstoreMediaSection.t` 是 `NutstoreVideo` 就走分片，没有开关判断 |
| 本地开关 | `zl.java:232-235` 的 `m(boolean)` 写 `NutstorePreferences.x`；`zl.java:228-230` 的 `m3390m()` 读回 | 界面开关「视频自动备份」 |
| 账号属性开关 | `v2/ui/albumbackupsetting/AlbumBackupSettingActivity.java:93-105`：`if (z && !userInfo.isPaidUser()) { 弹升级页; setChecked(false); return; }` | **付费用户才能开**；`isPaidUser` 来自 `common/UserInfo.java:81`，由 `getUserInfoV3` 落库 |

所以准确表述是：**分片上传是相册备份的付费功能，代码在正式包里可达，不是死代码，也不是被 feature flag 关闭的实验功能。**

未发现「分片开关」之类的独立 flag：`n/g.java` 是空 Companion 类（`n/g.java:6-13`，只有私有构造器），没有任何字段可作为 flag；`n/z.java:6-8` 只有 `void D(int)` 一个回调方法。

## 4. 问题 3：500 MiB 是客户端硬限

### 4.1 常量与文案

| 位置 | 内容 |
|---|---|
| `common/g.java:25` | `public static final long T = 524288000;`（500 MiB） |
| `utils/y.java:10-12` | `public static long D() { return 500L; }` —— 文案里的「500」 |
| `R.java:4581` / `:4595` | `upload_failed_source_file_too_big` / `upload_selected_file_too_big` |

### 4.2 四处前置检查（都在发请求之前）

| 位置 | 行为 |
|---|---|
| `delegate/xa.java:537-544` | `if (file.length() > 524288000)` → 返回 `qa(102, 提示文案, true)`，`z=true` 表示失败；否则 `i=231` 通过 |
| `service/NutstoreTransportService.java:94-95` | 连接任务执行前 `if (length > 524288000)` → toast `upload_failed_source_file_too_big` |
| `v2/service/uploadfiles/UploadFilesPrepareService.java:117-119` | 准备阶段 `else if (file.length() > 524288000) { i++; D(file); }` 计一个失败 |
| `o.java:66` / `:114` / `:167`（原 `SendToNutstoreIndex.java`） | 分享「发送到坚果云」`if (fileD.length() < 524288000) add(...) else this.e = true;` |
| `sources-recovered/nutstore/android/BrowserForUpload.java:133` | `if (new File(str).length() > 524288000) { toast; return; }` |
| `service/x.java:19`（`PhotoBucketService` 的 rx 过滤器） | `size > 0 && size <= 524288000 && !过滤隐藏文件` —— 媒体列表筛选，超限文件根本不进列表 |

`delegate/xa.java:537` 的调用方是 `delegate/i.java:57-63` 的 `boolean D(File)`（`TransportDelegate`），它只是把 `qa.e` 取反，属于上传前的通用校验入口。

### 4.3 分片通道没有这个检查

在 `n/h.java`、`n/v.java`、`n/l.java` 内搜索 `524288000` 与 `0x1f400000` 均 **0 命中**（命令见 §13.2）。也就是说：

**同一个客户端，手动上传 >500 MiB 被拒，相册备份视频 >500 MiB 却照传。** 这不是矛盾，是两条独立通道各自的策略。

### 4.4 服务端是否也有上限：待确认

客户端没有针对「服务端说文件太大」的错误码分支：

- `ErrorDetail` 只有 `errorCode` / `detailMsg` / `payload` 三个字段（`v2/data/remote/api/ErrorDetail.java:16-18`）。
- 搜索 `FileTooLarge|file_too_big|TooLarge|exceed`（`--include=*.java`）只命中第三方库，以及与 500 MiB 无关的 i18n 串。
- `ApiErrorInterceptor`（`ServiceGenerator.java:91-122`）对所有非 2xx 一律抛 `ServerException`，不区分语义。

结论：**500 MiB 是客户端自己的限制（已验证）；服务端是否另外限制，静态无法判定（待确认）。**

## 5. 问题 4：超过 500 MiB 时官方客户端的行为

| 场景 | 行为 | 证据 |
|---|---|---|
| 文件管理器 / 选择文件上传 | 直接拒收并提示「文件过大」 | `delegate/xa.java:537`、`BrowserForUpload.java:133` |
| 分享「发送到坚果云」 | 静默剔除该文件（`this.e = true` 后走后续提示） | `o.java:66/114/167` |
| 传输队列 | 执行前再拒一次（双保险） | `service/NutstoreTransportService.java:94` |
| 批量上传准备 | 计入失败数，跳过该文件 | `v2/service/uploadfiles/UploadFilesPrepareService.java:117` |
| 相册备份（视频） | **照传**，走分片通道，无大小检查 | `AlbumBackupService.java:591`（分支）|
| 相册备份（照片） | 走普通上传，但照片先被媒体筛选挡住 | `service/x.java:19` |

是否有「大文件走别的通道」的分支（P2P / 离线下载 / 桌面端提示）：**未发现**。

搜索方式与范围：

- `grep -rln "cloudp2p\|OfflineDownload\|offlineDownload" --include=*.java nutstore/android/` → 0 命中。
- `grep -rn "524288000" --include=*.java nutstore/` → 只有 §4.2 的 6 处，没有第 7 条「超限转其它通道」的路径。
- 上传相关常量表 `connection/w.java` 里只有 `/mcmd/uploadFile`（:23）与本目录的 5 个分片路径，没有第二个上传端点。

## 6. 问题 5：`metrics_name` 的真实值

`NutstoreApi.java:63` / `:66` 的 `@Query` 参数名引用的是 `com.bytedance.applog.aggregation.MetricsSQLiteCacheKt.METRICS_NAME`——字节跳动 AppLog SDK 的聚合表列名常量被误用在这里。

反查 `reverse/nutstore/sources/sources/com/bytedance/applog/aggregation/MetricsSQLiteCacheKt.java:13`：

```
public static final java.lang.String METRICS_NAME = "name";
```

所以 `storeBlock` / `storeBlockList` 的真实 Query 是 `name=<分片名>`。**已验证**（常量明文，非解密）。

## 7. 问题 6：`writeObjectMetaV1` 的 body（7 个键）

构造点在 `n/l.java:58-69` 的 `h()`（smali：`l.smali` 的 `h()V`，第 646-869 行）。7 个键里的 3 个是硬编码经 XOR 解密的字符串，逐个还原如下（解密器 `nutstore.android.v2.ui.newpreference.s.D` 与 `nutstore.android.v2.ui.albumbackup.v.D`，算法为从末位向前的交替异或）。

| # | 键 | 值 | 来源 |
|---|---|---|---|
| 1 | `objectType` | 字面量 `"file"` | 常量，未加密 |
| 2 | `operation` | **`"overwrite"`** | 键经 `albumbackup/v` 解出，值经 `newpreference/s` 解出 |
| 3 | `size` | `file.length()`（Long） | `n/l.java:63` → `l.smali:700-707` |
| 4 | `hash` | `calculator.E.J()` = **标准 Base64** 的 32 字节整文件 SHA-256 | `l.smali:721-728` → `d.java:42-44` → `s.java:61-66` |
| 5 | `path` | `NutstorePath.getNutstorePath()` 的 UTF-8 字节数组 | `l.smali:740-760` |
| 6 | `compressible` | **`true`**（`Boolean.valueOf(z)`，`z` 恒为真） | 键经 `albumbackup/v` 解出；`l.smali:779-797` |
| 7 | `blockList` | 每片的 **URL-safe** Base64(40 字节) 用 `\r\n` 连接，**末尾带一个尾随 `\r\n`** | `l.smali:799-820` → `h.java:58-70` → `d.java:56-58` → `s.java:68-82` |

两个容易写错的地方，单独强调：

1. **`operation` 不是 `"write"`，是 `"overwrite"`**（早前的压缩记录写反了）。键 `=#7!3';<<` 用 `albumbackup/v.D` 解出 `operation`，值 `f`+0x13+`l`+0x17+`~`+0x17+`` ` ``+0x11+`l` 用 `newpreference/s.D` 解出 `overwrite`。
2. **`hash` 用标准 Base64，`blockList` 内的每个分片名用 URL-safe Base64**，两者不是同一个变体。

`byte[]` 在 JSON 里的形态：Gson 2.8.5（`com/google/gson/internal/GsonBuildConfig.java:5`）把 `byte[]` 交给 `ArrayTypeAdapter`（注册于 `Gson.java:98`），序列化成 **JSON 数字数组**，不是 Base64 字符串。所以 `path` 字段在线上是 `"path":[47,100,111,99,...]` 这种形态。**已验证**（代码路径）；具体线上字节 **待动态验证**。

## 8. 分片协议完整还原

### 8.1 分片算法

| 项 | 值 | 来源 |
|---|---|---|
| 摘要算法 | SHA-256 | `common/c.java:30-36`（`MessageDigest.getInstance("SHA-256")`），`n/h.java:13` 取用 |
| 分片大小 | 4194304 字节（4 MiB） | `n/h.java:7` 常量 `e`，`:38-40` 的 `h.D(File)` 传入 |
| 读缓冲 | 4096 字节 | `n/h.java:8`、`n/v.java:17` |
| 分片名长度 | 40 字节（32 字节 hash + 8 字节大端长度） | `n/d.java:6`（`e = 40`）、`:28-36` |
| 分片名（标准） | `Base64(40B)` 含 `+` `/` 与 padding | `n/d.java:46-54` → `s.java:61-66` |
| 分片名（URL-safe） | 标准 Base64 后 `+`→`-`（43→45）、`/`→`_`（47→95），**不改 padding** | `n/d.java:56-58` → `s.java:68-82` |
| 整文件 hash | 标准 `Base64(32B)` | `n/d.java:42-44` → `s.java:61-66` |
| 分片列表名 | 把所有分片的 32B hash 依次喂给一个 SHA-256，再拼累计长度 → 同样的 40B 结构 | `n/h.java:43-56`（`J.update(xVar.D()[B)` 与累加 `xVar.D()J`） |
| 尾片 | 最后一片不足 4 MiB 时按实际长度入列 | `n/v.java:34-42` |
| 空文件 | 分片列表为空时，列表名用 `new byte[32]` 全零 + 长度 0 | `n/h.java:55` |

`n/h.java:58-70` 的列表串构造：

```java
StringBuilder sb = new StringBuilder(256);
for (x item : this.G) {
    sb.append(item.h());              // URL-safe Base64(40B)
    sb.append(IOUtils.LINE_SEPARATOR_WINDOWS);  // "\r\n"
}
return sb.toString();
```

smali 复核（`h.smali` 的 `D()Ljava/lang/String;`）：循环体内先 append `x.h()`，再 append `const-string "\r\n"`，**每个元素后面都跟分隔符**，所以最后一个是 `...\r\n`（尾随分隔符）。列表为空时 `const/4 v0, 0x0` 直接返回 null。

### 8.2 五个接口的调用顺序与参数

入口 `n/l.java:46-56` 的 `m2695D()`：

```
c.h()                    // 1. 算分片（本地 SHA-256，无网络）
if (m2691h()) return;    // 2. 秒传检查：GET mcmd/getMetaData，hash 相同即返回
if (checkBlockList()) h();  // 3. 列表已存在 → 只发 writeObject
else J();                   // 4. 否则逐片上传 → storeBlockList → writeObject
```

| 步骤 | HTTP | 参数 | 成功判据 | 来源 |
|---|---|---|---|---|
| 秒传检查 | `GET mcmd/getMetaData?list=false` | Query `sndId` / `sndMagic` / `path`；`etag`、`marker` 传 null | 响应 `MetaData.hash` 等于本地整文件 hash | `n/l.java:72-87`、`NutstoreApi.java:17-18` |
| 列表探测 | `POST /cmd/checkBlockListV1` | Body：`{"name": "<标准 B64 40B 列表名>"}` | 请求成功即认为列表存在（返回 true）；`ServerException.errorCode == "BlockListNotFound"` → false | `n/l.java:130-140` |
| 单片探测 | `POST /cmd/checkBlockV1` | Body：`{"name": "<标准 B64 40B 分片名>"}` | 成功即存在；`errorCode == "BlockNotFound"` → 需要上传 | `n/l.java:142-152` |
| 上传分片 | `POST /cmd/storeBlockV1` | Query `name=<标准 B64 40B>`；Body：分片原始字节，`application/octet-stream` | 响应码 **必须 204** | `n/l.java:154-156` |
| 提交列表 | `POST /cmd/storeBlockListV1` | Query `name=<标准 B64 40B 列表名>`；Body：UTF-8 的 `\r\n` 连接串 | 响应码 **必须 204** | `n/l.java:159-166` |
| 写元数据 | `POST /cmd/writeObjectMetaV1` | Query `sndId` / `sndMagic`；Body：7 键 JSON | 不看响应码，读完 body 即结束 | `n/l.java:58-69` |

逐片上传循环 `n/l.java:89-100`：

```
for (x block : blocks) {
    int i = blocks.indexOf(block);
    if (!checkBlock(block)) {
        storeBlock(block, readBytes(block, i));   // readBytes 用 RandomAccessFile，偏移 i*4194304
    }
    progress(((i + 1) / size) * 100);            // 每片完成才回调一次
}
storeBlockList();
writeObject();
```

### 8.3 分片读取的实际行为（影响可复刻性）

`n/l.java:110-128` 的 `readBytes(block, index)`：

- `new RandomAccessFile(file, "r")`，`seek(index * 4194304)`，`read(buf, 0, block.length())`。
- `block.length()` 是这一片的**实际字节数**（尾片小于 4 MiB），不是恒 4 MiB。
- `finally` 里 `nutstore.android.utils.ib.D(raf)` 关文件。

### 8.4 三处已知的健壮性缺口（复刻时不要照抄）

1. `storeBlock` / `storeBlockList` 返回 204 校验的布尔值**被忽略**：`n/l.java:94` 与 `:98` 都不看返回值，上传失败也继续往下走，最终由 `writeObject` 的结果兜底。
2. `checkBlockList` 的 catch 分支在非 `BlockListNotFound` 时只记日志，然后**仍然 return true**（`n/l.java:137-139`）——把未知错误当成「列表已存在」，是明确的 bug。
3. `m2691h()` 的 catch 里 `Intrinsics.areEqual(...)` 的返回值被丢弃（`n/l.java:84`），只剩 `return false`，秒传失败一律走全量上传。

这三条不影响「协议可复刻」的判断，但本项目实现时应改为显式错误传播。

## 9. 与当前 Rust Adapter 的差距

| 能力 | 现状 | 分片需要什么 |
|---|---|---|
| 上传 | `rust/core/src/nutstore_backend.rs` 的 `upload`，单请求裸字节流，`local_file::file_body` 走 `send_file` | 需要新增 4 个请求构造 + 每片独立请求 |
| 大小上限 | `nutstore_files::MAX_UPLOAD_BYTES = 524_288_000` | 与客户端普通上传一致；分片通道本身不受此限 |
| SHA-256 | **没有**。`rust/core/Cargo.toml` 无 `sha2` 等依赖，`rust/core/src/base64.rs` 只有标准 `encode` / `encode_str`（`base64.rs:11`、`:35`），无 URL-safe 变体 | 需要 ①SHA-256 ②URL-safe Base64（`+`→`-`、`/`→`_`，保留 padding） |
| 秒传 | 无 | 需要按 hash 比对 `getMetaData` 响应 |
| 进度 | `TransferReport { bytes, resumed_from }` 只在完成后给出 | 分片进度是「已完成片数」，不是实时字节进度（与 T-203 §E2 的结论一致） |

## 10. 服务端接受度：全部待确认

以下都无法用静态证据判定，**必须动态验证（需用户授权、真实账号）**：

1. `checkBlockV1` / `checkBlockListV1` 在「不存在」时到底返回 HTTP 404 + `errorCode` 还是 200 + 业务码（客户端用 `ServerException` 兜，说明依赖非 2xx）。
2. `storeBlockV1` 是否真的要求 204，还是 200 也可。
3. `writeObjectMetaV1` 的 7 个键是否全部必填（尤其 `compressible` 与 `operation="overwrite"` 的语义）。
4. 分片列表名（SHA-256 of concatenated hashes）的计算方式是否与服务端一致。
5. 服务端是否对「付费用户 / 视频类型」另设限制——客户端只在视频分支调用，可能是因为业务策略，也可能只是因为只有那个功能需要。
6. `path` 字段用 JSON 数字数组（Gson byte[]）是否被服务端按字节序列解读。

## 11. A / B / C 判定

### 11.1 三种候选的论证

**B（存在但不可复刻）被排除**：

- 无 native：分片链路 5 个类（`n/h`、`n/v`、`n/d`、`n/s`、`n/l`）全为纯 Java/Kotlin，无 `native` 方法，无 `System.loadLibrary`。
- 无密钥：所有算法输入都可从公开参数推导（SHA-256 + Base64），`writeObject` 的 3 个加密键已完整解出，不存在运行时密钥。
- 无服务端下发开关：`n/g.java` 是空 Companion，没有任何 flag 字段。
- 无闭源依赖：`MessageDigest`、`RandomAccessFile`、`Base64` 都是 JDK 内置。

**C（不存在 / 从未启用）被排除**：

- 有完整实现（`n/l.java` 167 行）、有唯一业务调用点（`AlbumBackupService.java:611`）、有付费门槛（说明是正式功能）。

**A（存在且可复刻）成立**，但附两条前置条件。

### 11.2 结论

> **A —— 分片协议存在且可复刻。**

前置条件（都不是技术不可行，而是流程/验证缺口）：

1. **需要新增 SHA-256 实现**。当前 `rust/core/Cargo.toml` 没有 `sha2` 之类依赖，`base64.rs` 也没有 URL-safe 变体。新增依赖必须先走 ADR 批准（AGENTS.md 第 3 条）。
2. **服务端接受度 100% 未验证**（§10 六条）。按项目规则，「可复刻」不等于「服务端会接受」；真正开放分片上传前必须先取得动态证据。

### 11.3 对 T-203 工作 D 的含义

- 判 A 只意味着**可以为分片单独立项**，不意味着当前任务就要实现它。
- 工作 D（普通上传端到端）**不依赖分片**：500 MiB 以内的文件走单请求裸流即可，与现有 `nutstore_backend.rs` 一致。
- 分片实现建议单独立项（例如 T-204），并先解决 SHA-256 依赖的 ADR。

## 12. 需要更新的既有结论

`docs/evidence/index-坚果云.md` 中以下三处已被本次取证推翻，应同步修正（本文件不代改，留给归档时统一处理）：

| 位置 | 旧文字 | 应改为 |
|---|---|---|
| `index-坚果云.md:316` | 「无分片上传…全仓无调用点，属未启用的死代码」 | 「分片上传仅用于相册备份视频（付费功能），唯一实现 `nutstore.android.n.l`，唯一调用点 `AlbumBackupService.java:611`」 |
| `index-坚果云.md:370` | 「未启用的分片上传：…」 | 「相册备份视频专用分片上传：…」 |
| `index-坚果云.md:423` | 「分片上传接口存在但未启用 ｜ 已验证（无调用点）」 | 「分片上传仅用于视频自动备份（付费）｜ 已验证」+ 新增「客户端 500 MiB 限制」「服务端是否接受分片协议 → 待确认」两行 |
| `index-坚果云.md:312` | 客户端硬限制只列 4 处 | 补 `service/x.java:19`、`o.java:66/114/167`、`BrowserForUpload.java:133` |

## 13. 检索方法与「未发现」清单

### 13.1 baksmali 复核命令

```
baksmali d -j 4 --classes \
  'Lnutstore/android/n/l;,Lnutstore/android/n/h;,Lnutstore/android/n/v;,Lnutstore/android/n/x;,\
  Lnutstore/android/n/u;,Lnutstore/android/n/d;,Lnutstore/android/n/s;,\
  Lnutstore/android/v2/data/remote/api/NutstoreApi;,\
  Lcom/bytedance/applog/aggregation/MetricsSQLiteCacheKt;' \
  -o /tmp/nts3 /tmp/nts2/classes2.dex
```

baksmali 2.5.2（`/usr/bin/baksmali`）。复核过的点：`d.smali` 的 4 个字符串/字节方法、`h.smali` 的 `m2689D`（更新的是 `x.D()[B`，即 32 字节 hash，不是 40 字节）、`v.smali` 的分片循环、`l.smali` 的 `h()V` 7 键与 `J()Z`（storeBlockList）的 body 构造。

### 13.2 关键搜索与结果

| 目的 | 命令 | 结果 |
|---|---|---|
| 分片接口调用点 | `grep -rn "checkBlock(\|checkBlockList(\|storeBlock(\|storeBlockList(\|.writeObject(" --include=*.java reverse/nutstore/sources` | 主产物 0 命中；`sources-recovered/n/l.java` 各 1 处 |
| 分片路径字面量 | `grep -rn "/cmd/checkBlockV1" --include=*.java` | 只有 `NutstoreApi.java:11`（注解） |
| 分片通道内的大小检查 | `grep -rn "524288000\|0x1f400000" reverse/nutstore/sources/sources/nutstore/android/n/` | **0 命中** |
| 反射是否触及分片 | `grep -rn "Method.invoke\|getDeclaredMethod\|Proxy.newProxyInstance" ... \| grep -i "block\|writeObject\|NutstoreApi"` | **0 命中** |
| 是否有第二个上传通道 | `grep -rn "cloudp2p\|OfflineDownload\|offlineDownload" --include=*.java nutstore/android/` | **0 命中** |
| 500 MiB 全部出处 | `grep -rn "524288000" --include=*.java nutstore/` | 6 处，见 §4.2 |
| `metrics_name` 常量 | `grep -n "METRICS_NAME" com/bytedance/applog/aggregation/MetricsSQLiteCacheKt.java` | `:13` = `"name"` |
| 视频备份的付费门槛 | `AlbumBackupSettingActivity.java:93` | `if (z && !userInfo.isPaidUser())` |

### 13.3 明确「未发现」的四项

1. **未发现**分片通道的 feature flag：搜索范围 `reverse/nutstore/sources/sources/nutstore/android/n/` 全部 8 个类，结果是无任何布尔字段；`n/g.java` 是空 Companion。
2. **未发现**服务端「文件过大」错误码的客户端处理：搜索范围全仓 `--include=*.java`，关键词 `FileTooLarge|file_too_big|TooLarge|exceed`，结果只命中第三方库与 i18n 串。
3. **未发现**超过 500 MiB 时的其它上传通道（P2P / 离线下载 / 桌面端）：搜索范围 `nutstore/android/`，关键词 `cloudp2p|OfflineDownload|offlineDownload`，0 命中；上传端点常量表 `connection/w.java` 只有 `/mcmd/uploadFile` 与 5 个分片路径。
4. **未发现**分片协议的独立开关字段（如「大文件用分片」）：`n/l.java` 全文无布尔参数，构造器只接受 `File`、`NutstorePath`、`ProgressCallback`。

## 14. 可信度汇总

| 结论 | 可信度 |
|---|---|
| 5 个分片接口有唯一实现与唯一调用点 | 已验证 |
| 分片大小 4 MiB、摘要 SHA-256、分片名 40 字节大端长度 | 已验证 |
| 标准 Base64 用于 Query，URL-safe 用于 blockList 正文 | 已验证（smali 方法描述符 + 实现双向核对）|
| `writeObject` 的 7 个键与取值 | 已验证（smali + XOR 解密双核对）|
| `operation="overwrite"`、`compressible=true` | 已验证 |
| 500 MiB 是客户端硬限 | 已验证（6 处代码）|
| 服务端是否有上限 / 是否接受分片协议 | 待确认（静态无法判定）|
| 视频备份面向付费用户 | 已验证（`isPaidUser()` 判定在开关回调里）|
| 服务端与客户端分片列表名算法一致 | 待确认 |
| 分片实现无 native / 无密钥 / 无闭源依赖 | 已验证（5 个类全文）|
