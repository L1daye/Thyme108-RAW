# Thyme108 RAW

**Xiaomi Mi 10S のための、真の Bayer 108 MP RAW カメラ — Kotlin、Jetpack Compose、Material 3 Expressive によるネイティブ実装。**

<p align="center">
  <img src="docs/media/banner.png" width="100%" alt="Thyme108 RAW — カメラ開口部の RAW エンブレムを配したダークなエディトリアル調バナー。サブタイトルは 108MP True Bayer RAW Camera · Jetpack Compose M3E、センサー／フォーマットのルーラーは 12032×9024 · 10-bit CFA / Linear DNG · SOF3 Lossless · S5KHMX">
</p>

<p align="center">
  <a href="RELEASE_NOTES.md"><img src="https://img.shields.io/badge/version-v1.4.0--beta-E4573B?style=flat-square&amp;labelColor=151820" alt="バージョン v1.4.0-beta"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-C7B27D?style=flat-square&amp;labelColor=151820" alt="ライセンス GPL-3.0"></a>
  <img src="https://img.shields.io/badge/stack-Kotlin%20%2B%20Jetpack%20Compose%20M3E-8A90E8?style=flat-square&amp;labelColor=151820" alt="スタック: Kotlin + Jetpack Compose M3E">
  <img src="https://img.shields.io/badge/device-Xiaomi%20thyme%20%2F%20S5KHMX-89A8A3?style=flat-square&amp;labelColor=151820" alt="デバイス: Xiaomi thyme / S5KHMX">
</p>

<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <strong>日本語</strong></p>

**Thyme108 RAW は、Xiaomi Mi 10S（`thyme`、S5KHMX）向けのオープンソースなネイティブ Android カメラです。** ベンダーが処理した JPEG だけを正解とするのではなく、フル解像度の Bayer センサーサンプルを真の DNG RAW として保持し、可逆圧縮、キャリブレーション済みメタデータ、任意のネイティブ演算出力を加えます。本 **v1.4.0-beta / versionCode 23 プレリリース（Batch 1、Batch 2 で拡張・正式署名済み）**は、v1.3 の Simplex グレイン、v1.2 の 108MP mono108 Linear DNG、v1.1 のフィルター／LUT／JPEG ベイクに、全 **20** 本の spektrafilm ランタイムフィルムを収めた読み取り専用 `THYMELUT` v1 バイナリライブラリ、分類フィルター、設定に保存される内蔵お気に入りを追加します。Fotufilm 分岐は記録済みの Windows ツールチェーンゲートで停止し、**同梱 FOTU LUT は 0 本**です。合成例や第三者 APK のリソースは含めません。特定デバイス向けであり、汎用カメラではありません。

## 目次

- [Thyme108 RAW が存在する理由](#thyme108-raw-が存在する理由)
- [赤いハレーション、レイアウト修正、正式署名 v1.4.0-beta（Batch 2）](#赤いハレーションレイアウト修正正式署名-v140-beta-batch-2)
- [オープンなスペクトル LUT ライブラリと THYMELUT（v1.4.0-beta Batch 1）](#オープンなスペクトル-lut-ライブラリと-thymelutv140-beta-batch-1)
- [RAW と画像処理パイプライン](#raw-と画像処理パイプライン)
- [フィルタープリセットと LUT ライブラリ（v1.1.0-beta）](#フィルタープリセットと-lut-ライブラリv110beta)
- [108MP モノクロ Linear DNG（v1.2.0-beta）](#108mp-モノクロ-linear-dngv120beta)
- [オーガニックフィルムグレイン（v1.3.0-beta）](#オーガニックフィルムグレインv130-beta)
- [SpektraLab 連携とスペクトルフィルム LUT パック（v1.3.0-beta）](#spektralab-連携とスペクトルフィルム-lut-パックv130beta)
- [アーキテクチャ](#アーキテクチャ)
- [この Beta でできること](#この-beta-でできること)
- [スクリーンショットツアー](#スクリーンショットツアー)
- [ビルドと署名](#ビルドと署名)
- [実測された Release エビデンス](#実測された-release-エビデンス)
- [対象デバイスと Beta の制限](#対象デバイスと-beta-の制限)
- [セキュリティとプライバシー](#セキュリティとプライバシー)
- [コントリビューション](#コントリビューション)
- [ライセンスと帰属表示](#ライセンスと帰属表示)

## 赤いハレーション、レイアウト修正、正式署名 v1.4.0-beta（Batch 2）

**Batch 2 で v1.4.0-beta / versionCode 23 を完成させました。** Batch 1 独立検証の 2 件のブロッカーを修正し、独立した CineStill 800T 風の赤いハレーションを追加し、既存のメンテナ keystore で正式署名しました。20 本の spektrafilm `THYMELUT`、8 本の ColorMatrix、Simplex グレイン、分類・お気に入り、mono108、単一 `Image` のフィルターストリップは維持しています。

- **設定と互換性。** `halation_strength` は `off`（既定）/ `subtle` / `strong`、`halation_bake_jpeg` は既定 `false` で、`look_bake_jpeg` と `grain_bake_jpeg` から完全に独立です。両方とも `thyme108_prefs` に保存され、poll スナップショットと `CameraState` に現れ、schemaVersion=1 プリセットの任意フィールドです。古いプリセットで欠落時は `off/false` に安全に戻り、新規エクスポートは **49** フィールドです。LOOK ページに「红色光晕 · Halation」の強度、独立 JPEG 書き込みスイッチ、API 案内、LUT ごとの予約 `hasHalationHint` を追加しました（SPK 20 本はすべて false、Fotufilm 項目は偽造しません）。
- **リアルタイム GPU プレビュー。** API 33 以上では `色/LUT → ハレーション → グレイン` の順です。実機で安定して動く経路は単一パス二重リング `HALATION_AGSL` のフォールバックです。BT.601 の Y>0.72 をソフトニーでハイライト抽出し、中心 1 点と回転した 8-tap リング 2 組（重み 0.18 / 0.52 / 0.30）を評価、暖かい橙赤 `(1.00, 0.22, 0.03)` を加算し、未変更の `GRAIN_AGSL` に渡します。`RenderEffect` は単一入力の関数ツリーであり、第二の多入力ブレンドなしではぼかしたハイライト枝を元画像へ加算できないため、ハードウェア分離ガウス枝は搭載していません。API 29–32 ではリアルタイム非対応を明示し、JPEG-only ベイクは利用可能です。mono108 はプレビューと中性ペア JPEG の双方で色付きハレーションを抑制します。
- **ネイティブ C JPEG-only ハレーション。** `look_bake_jni.c` はカラー行列/LUT 後に 1/8 解像度のハイライト超過 float マップ（108MP で **1504×1128 / 6,786,048 bytes**）を作り、分離型ガウスを 2 パス（subtle σ4.0・ゲイン0.22、strong σ6.0・ゲイン0.42）、バイリニア拡大後に `grain_delta` の直前で同じ暖色を加算します。ワーカーごとの行・列スクラッチは最大 **48,128 bytes**、ネイティブ合計ピーク **6,834,176 bytes**、戻る前に解放して `halationFreed=true` を記録します。3 層回転 2D Simplex コアは不変で、`grainStateless=1 grainAllocBytes=0` のままです。
- **最終 clean Debug 実機検証。** APK **71,173,227 bytes**、SHA-256 `1c44f61153fbbbe2a02fc9031e2fe813ec84aa2864071f81fe16de840a2ed7c9`。`v110test:halation` **12/12**、既存 `v110test:grain` **17/17**、`luts14` **7/7**。プレビュー FPS は off **29.28–30.12**、subtle **29.64–30.11**、strong **29.71–30.09**。実 108MP `dng_jpeg` 3 組（原色、LUT なし、グレインなし）：off は JPEG エンコードのみ **1,418.790 ms**、Java ヒープ増 **4.512 MB**。subtle はネイティブ **2,491.145 ms**、ベイク全体 **4,130.063 ms**、ヒープ **10.039 MB**。strong はネイティブ **2,408.207 ms**、全体 **3,996.245 ms**、ヒープ **8.902 MB**。参考としてカスタム TLUT + strong ハレーション + strong/coarse グレインの融合撮影も成功し、ネイティブ **12,806.181 ms**、全体 **14,372.151 ms**、ヒープ **29.910 MB** でした。この最重量経路は明らかに遅く、実測の記録であり一般化しません。`heapDeltaMB` は Java 管理ヒープの変動で、ネイティブ確保量ではありません。
- **RAW/DNG 純度。** 最終 3 枚の DNG は RAW16 を **108,576,768** サンプル全数書き込み、ファイル末尾に正確に終了、`badRows=0`、`allZeroRows=0`、最大 1023、高 ISO の孤立ゼロは 20 / 10 / 18 個です。RAW16 と IFD0 プレビューは JPEG ベイク経路を通らず、ネイティブ／アプリログは `dngUntouched=true` / `ifd0Untouched=true`。抽出 IFD0 は RGB JPEG（保存 1504×1128、Orientation 6）です。未グレーディング IFD0 に同パラメータのオフラインハレーションを適用すると、subtle・strong 撮影は予測との MAE が低下し、off 対照は上昇しました（subtle **4.91941→4.90223**、strong **4.96656→4.43874**、off は一致する subtle 予測で **4.42909→4.60374**）。白色 LED ROI の赤−緑増分は実ペア JPEG で明瞭、IFD0 では大幅に小さいです。3 枚は別々の自動露出フレームなので、これは方向性のある分離証拠でありクロスフレームのバイト一致 oracle ではありません。
- **2 件のブロッカー修正。** 3 言語 README、Release Notes、例からホスト絶対パスをすべて除去しました（`leakHits=0`）。横向き 90°/270° でストリップ展開時、光学レベル一式を **28u** 上へ移動し、下側アークと `10°/0°/10°` ラベルを y450u のカテゴリ列から離しました。0°/180° は従来位置です。4 方向の合成 Debug 回転スクリーンショットと 100% ハレーション裁切ボードは TopMost ダイアログで人手目視し合格を確認しました。
- **正式ローカル署名。** `Thyme108-RAW-v1.4.0-beta.apk` **5,938,577 bytes**、SHA-256 `7d2769fdcc219d0fa7150ae7fb744c64164c1681d180e06d5f86316504736207`。`apksigner` は **APK Signature Scheme v3**、RSA **4096**、証明書 SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7`（v1.3.0-beta と同一）を検証。v1/v2/v3.1/v4 は false と報告。`aapt2` は `app.thyme108.compose`、versionCode 23、versionName 1.4.0-beta、minSdk29/targetSdk33/compileSdk37、非 debuggable を確認。`zipalign -c -P 16 -v 4` 成功。単一 DEX **3,236,880 bytes / 16,650 strings**、debug ヒット **0**、production マーカー **71/71**、`nativeDebugProp` ちょうど **1**。24 の LUT 資産と 3 ライセンスはソース一致、再構築 `libthyme_sof3.so` は **95,672 bytes** SHA-256 `c4e84bac…3436c45d`。署名 APK は前回署名 v1.3 より 259,446 bytes 小さいです。Mi 10S で Debug を削除後に署名版をインストールし、元のユーザー設定を復元して、コールド起動、ライブプレビュー、ストリップ展開、ハレーション切替、お気に入り永続化、C1 プリセット保存／適用／再起動保持をスモーク確認。プロジェクトのクラッシュや新規 tombstone はありません。
- **既知の制限。** Fotufilm は **変換 0/54、同梱 0** のままです。`hasHalationHint=true` は 0 で、CineStill 800T/400D を同梱 LUT と偽りません。ハレーションは汎用スタイル効果で、Fotufilm profile のベイクを主張しません。Magisk 側の診断ログ収集は保留項目であり対象外です。API 29–32 の実機ハレーションは旧端末で未実行（UI フォールバック文言のみ実装）で、実測ライブ経路は Mi 10S Android 13 API 33 です。4 方向は合成 Debug framebuffer 状態で物理回転の軌跡ではありません。push、tag、GitHub Release は行いません。

## オープンなスペクトル LUT ライブラリと THYMELUT（v1.4.0-beta Batch 1）

**v1.4.0-beta / versionCode 23** は Debug 実機検証と **未署名 Release 監査**までの Batch 1 であり、正式署名は Batch 2 統合後まで意図的に延期しています。以下の v1.3 章はその版の歴史的記録で、内蔵 8 本、`.cube` 資産、LRU-16 などの記述は本節で更新されます。

- **THYMELUT v1 と共通デコードモデル。** 内蔵資産は固定リトルエンディアン `.tlut` です。8 バイト magic `THYMELUT`、`uint16 version=1`、`uint16 size=25`、`uint16 flags=0`、`uint16 reserved=0`、続いて `size³ × 3` 個のリトルエンディアン `uint16` RGB（`[0,65535] → [0,1]`、R が最速、次に G、B）、暗黙ドメイン `[0,0,0]..[1,1,1]`。25³ は **93,766 bytes** です。`ThymeCube.parseTlut` は magic/version/size/flags/reserved/厳密な長さを検証し、ユーザー `.cube` と同じ不変 `ThymeCube` を返します。既存の `CUBE_AGSL`、CPU ストリッププレビュー、`nativeBakeCube` / `nativeBakeCubeGrain` をそのまま再利用し、ユーザー `.cube` インポートと `ThymeCube.parse` は不変です。解析済みテーブルの LRU は **32**、内蔵読み込みは資産長と SHA-256 を検証します。
- **spektrafilm 全 20 本。** **Andrea Volpato / spektrafilm**、上流 `https://github.com/andreavolpato/spektrafilm` の **`3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`** から、25³、display-referred sRGB → sRGB `[0,1]`、`1lut`、`stops_above_midgray=3.0`、`cam16ucs` でオフライン生成します。4 本のリバーサルはネガペーパーなしの直接スキャン、ネガは対応ペーパーを使用。旧 8 id の浮動小数点マスターは数値完全一致、8 個の ColorMatrix id も維持します。追加は X-Tra 400、Ektachrome 100、Ektar 100、Kodachrome 64、Portra 160、Portra 800、Portra 800 Push 1/2、Ultramax 400、Verita 200D、Vision3 200T、50D。新しい Kodak スチルネガは上流 `target_print` の Portra Endura に合わせます。ルートと assets の `LICENSE-SPEKTRAFILM.txt` はバイト不変（`7a492239…f6b7e3`）。バイナリ形式変換と uint16 量子化の変更表示を含め **CC BY-SA 4.0** で同梱します。
- **精度とオフライン確認。** 要求された 5 本以上の抜き取りより強く、全 20 本を網羅検証しました。最悪ノード／チャンネル誤差 **7.62949e-6**（`1/65535` 未満）、ColorChecker 24 の最悪 ΔE00 **0.002779**（0.01 未満）。浮点マスターと再現用ベイクスクリプトは Git 外の証拠に置き、Git にはバイナリ派生物、manifest、ライセンスのみを収めます。20 本の個別ボードと 4 本の全庫ボードで ColorChecker 24、肌、屋外の空／建築、卓上静物を確認。全レンダーは有限で全黒／全白フレームなし、輝度相関最小 **0.96898**、これら入力での真白クリップなし。利用可能な spektrafilm に白黒ランタイムプロファイルはなく Fotufilm もゲート停止のため、白黒フィルムの量子化標本は取得不能でした。代わりに高彩度リバーサルを含む利用可能な全 20 本を検証しています。
- **Fotufilm の帰属とハードゲート。** **MUAStudio Inc. / Fotufilm**、`https://fotufilm.com`、`https://github.com/DhaliwalX/fotufilm-engine` の **`39cdc688ab6864daeb7b58e902384a100b2ef9de`**、**CC BY-SA 4.0** を明記します。上流 `licenses/FILM-PROFILES.json` が列挙する 54 本のランタイムフィルムだけが対象です。`LICENSE-FOTUFILM-PROFILES.txt`（`4fe8b23d…a9daa`）と `LICENSE-CC-BY-SA-4.0.txt`（`0bdfb020…54ec5`）をリポジトリ直下と assets にバイト単位で複製しました。Windows の `tools/build-desktop-engine-windows.ps1 -VogelOnly` は macOS/Linux 用 `prepare-windows-engine-assets.sh` が先に生成する `build/windows-assets` が無く失敗し、CMake 設定は `flatc` 不在、加えて `slangc`／Vulkan ヘッダーも不在でした。15 分ゲートにより **変換 0/54、同梱 FOTU 0**。パラメータ推測、合成サンプル、第三者 APK の展開、上流ソースの vendor は行いません。将来変換する場合も対象は許可されたランタイム profile のみで、25³ uint16 `THYMELUT` を同一 CC BY-SA 4.0 で配布する仕様です。現 UI は変換済みとは表示しません。
- **分類、出典バッジ、お気に入り。** 右下ストリップと LOOK 設定に `all / fav / neg / slide / cine / bw / creative / user`。SPK 20 本は **neg 11 / slide 4 / cine 5**、bw/creative は空、FOTU は 0 です。内蔵スターは `thyme108_prefs` の `favorite_builtin_lut_ids` のみに保存し、読み取り専用 assets やユーザー manifest を書き換えません。設定に分類チップ、塗り／枠スター、`SPK`/`FOTU` 出典バッジを追加。ストリップは 4 姿勢すべてで同じ framebuffer 座席を保ち、カテゴリ文字だけがその場で回転、現在のカテゴリの可視カードのみを構成、単一 `Image` と 180 ms スロットルは不変です。展開時は縦向きの光学レベル読み取りを譲り、0/90/180/270° で RawStackMarker、レベル、手ぶれ注意との衝突を確認しました。
- **実機検証とパッケージ監査。** Mi 10S Android 13 の最終 clean Debug APK `0d7d8c71…fbe354`（71,140,459 bytes）で `luts14` **7/7**、再起動検証 **2/2**。20/20 の厳密・有限解析、2 周目 20 ヒット、33 個目の一意 id で初めて追い出し、LRU 順序保持、不正 TLUT ヘッダー 7/7 拒否。ウォームアップ後の Velvia 解析中央値 **0.2302 ms**、同機 ASCII `.cube` **58.61 ms**（254.6×）、従来 193 ms 基準では **838.3×**。全 20 本平均 **0.1386 ms**。設定スターは強制停止／再起動と端末再起動をまたいで保持。展開スクロールは **27.70–29.92 fps**、空カードなし、アプリプロセス CPU はジェスチャー＋採取区間で平均 **128.93%**（1 コア基準）、折りたたみ時 **87.19%**。Ektachrome 100、Ektar 100、Kodachrome 64 の実 108MP `dng_jpeg` 3 組はすべて `dngUntouched=true ok=true`、全解像度ペア JPEG のみベイク、RAW16 は完全でファイル末尾に正確に終了しました。最終 **未署名** Release APK は **5,909,905 bytes**、SHA-256 `b782a81a1a5e14e3eb54f6b497595b769c552d8e250331e8cc49b2a7b2dce782`。単一 DEX **3,224,356 bytes / 16,575 strings**、debug ヒット **0**、production マーカー **56**、`nativeDebugProp` ちょうど **1**。24 LUT 資産はソースとバイト一致（20 TLUT 生 1,875,320 B／APK 内圧縮 1,851,006 B、**31.32%**）。DEX 54.56%、ネイティブライブラリ 2.12%、`resources.arsc` 2.31%、manifest＋ライセンス 0.32%、その他 8.31%、コンテナ overhead 62,885 B。JNI ライブラリは不変で 89,488 B `d49490fd…2db76c`。テスト MediaStore 行と私有ファイルを削除し、公式元 prefs をバイト単位で復元しました。詳細なレポートと証拠：ローカル release verification bundle（リポジトリ外に保管）。

## Thyme108 RAW が存在する理由

一般的なスマートフォンのカメラは、ギャラリーに写真が届く前にセンサーの測定値を完成品の画像へ変えてしまいます。デモザイク、ノイズ除去、シャープニング、トーンマッピング、圧縮は、ベンダーの画像信号パイプラインの中で行われるからです。その出力は便利ですが、最終的な画素はもはやセンサーが測った内容を忠実に記録したものではありません。

Thyme108 RAW は、このために設計されたただ一つのデバイス上で別の道を歩みます。スマートフォンの既存の 108 MP 撮影環境を通して **12032×9024、10-bit Bayer RAW16** フレームを取得し、CFA プレーンそのものを単体の DNG 1.4 コンテナに格納します。フォトグラファーはその後、デモザイク、ノイズ処理、ホワイトバランス、レンダリングを自分で決められます。Thyme108 が提供するのは撮影、圧縮、キャリブレーション、検査のためのツールであり、スマートフォンを汎用のレンズ交換式カメラのふりをさせることはありません。

このシステムは、既存の Camera2 エンジン（`app.camprobe`）を土台にしたクリーンルーム実装の **Kotlin + Jetpack Compose Material 3 Expressive** アプリケーションです。組み込みブラウザーの UI はありません。ネイティブ処理コアは、このリポジトリにある C ソースからコンパイルされます。

## RAW と画像処理パイプライン

### センサーフレームから DNG まで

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

- **フル解像度の CFA キャプチャ。** `LegacyActivity` はカメラを `W = 12032`、`H = 9024` でアームします。RAW フレームは 1 チャンネルの Bayer モザイクで、公称 10-bit レンジを `uint16` ワードに詰め込んでいます（診断レンジ `0..1023`、黒レベルペデスタル `64`）。実際の B2 ストリームは、プラットフォームが RGGB と報告するにもかかわらず、経験的に **GRBG** です。メタデータと LinearRaw カーネルは検証済みの GRBG 位相に従います。非圧縮 RAW のペイロードは **217,153,536 バイト**（`12032 × 9024 × 2`）です。
- **パッケージング前の整合性検証。** RAW 経路は意図的に保守的です。インストール済みの B2 プロキシ環境が既知のベンダーライブラリーハッシュと一致している必要があり、アプリは返されたフレームの長さとサンプルを検査してゼロ埋めや不完全なデータがないか確認し、不完全な DNG の公開を拒否します。ベンダーライブラリーファイルへ書き込むことは一切なく、`ThymeB2Bridge` は既にインストールされた環境へ `su` 経由でアクセスします。このブリッジが利用できない場合でも通常の JPEG 撮影は続けられますが、それは **108 MP DNG のキャプチャではありません**。
- **独自の DNG ライター。** `ThymeDngWriter` は `java.io` だけを使って TIFF／DNG 構造を直接書き込み、Android の `DngCreator` には依存しません。キャリブレーション、向き、露出メタデータ、任意の LSC opcode、クロップや Look のタグについては後述します。ネイティブエンコーダーは RAW データを読み取り専用で扱い、公開するファイルは `image/x-adobe-dng` として MediaStore に渡されます。

### 必須の KernelSU モジュール Thyme108 B2 Proxy

> **カメラアプリだけでは 108 MP RAW は有効になりません。** 真の RAW／DNG パイプラインを使うには、Xiaomi Mi 10S 上で **KernelSU** がすでに動作しており、作者の **Thyme108 B2 Proxy** KernelSU モジュールがインストール済みかつ有効・稼働中である必要があります。これは **必須の実行時コンポーネント**であり、任意のアクセサリーではありません。root バイナリー、モジュールバイナリー、ベンダープロキシのソース、鍵のいずれも、この Git リポジトリには追跡されていません。

この Beta に対応するモジュールリリースを使います。**Thyme108 B2 Proxy `v0.3-dma-sync-integrity`（versionCode 3）**、作者は **L1daye** です。宣言されている説明は “Runtime raw16 proxy with DMA-BUF cache invalidation and bounded whole-frame completion gate; keep mode off for daily use.” です。

1. Mi 10S でプロジェクトの [GitHub Releases ページ](https://github.com/L1daye/Thyme108-RAW/releases/tag/v1.0.0-beta) を開き、モジュール資産 **`Thyme108-B2-Proxy-v0.3-dma-sync-integrity.zip`** をダウンロードします。添付の `SHA256SUMS.txt` と照らして SHA-256 を検証してください。モジュールは対応するデバイス／ファームウェア向けの Release 資産としてのみ配布され、ソースへコミットされることはありません。
2. **KernelSU Manager** でその ZIP をモジュールとしてインストールし、端末を再起動して、**Thyme108 B2 Proxy** が一覧にあり、有効かつ稼働中であることを確認します。先に端末をバックアップし、Root／モジュールに伴うリスクを理解してください。これはアプリの外で行う端末側の変更です。
3. Thyme108 RAW を起動します。最初の本格的な RAW 撮影が `su` を呼び出すので、プロンプトが表示されたら KernelSU Manager で **Thyme108 Compose** へのスーパーユーザー要求を承認します。この許可がない場合、アプリは B2 が利用できない旨を報告し、通常の JPEG にフォールバックします。
4. アプリは保護された RAW 撮影ブリッジを通してのみプロキシをアームし、処理終了後にモードを `off` へ戻します。診断用の `raw16` モードを日常使いで有効のままにしないでください。モジュールが存在しない、無効、または非対応の場合でも、アプリはビルド、起動、プレビュー、通常 JPEG の撮影はできますが、**DNG、SOF3、LinearRaw は得られません**。

このモジュール要件は、後述するユーザー向けの 2 つの任意 Root 実験スイッチとは別物です。これらのスイッチは機能ごとの追加同意があった場合に限りバックライト／充電を制御しますが、B2 モジュールとその初回の KernelSU 許可は、フル解像度 RAW 撮影の前提条件です。

### 3 つの出力モード

出力セレクターは 3 つの状態を循環します。Camera のツールドロアーと Settings の両方にあり、旧来の `skip_jpeg_on_dng` 設定は同等の状態へ移行され、選択中のモードはプリセットバックアップにも保存されます。

| モード | 書き出される内容 | アプリ内での動作 |
|---|---|---|
| **`dng_only`** — DNG のみ | 単体の **シングル IFD** DNG を 1 つ。ペア JPEG は要求しません。 | RAW 優先のピュアなワークフロー。DNG には引き続き SOF3 可逆圧縮を使用できます。Quick Review は埋め込みプレビューの代わりにプロフェッショナル向けのプレースホルダーを表示し、100% を無効化します。真の RAW 統計は引き続き利用できます。 |
| **`dng_jpeg`** — デュアル保存 *（既定）* | **デュアル IFD DNG**（IFD0 に同じフレームを縮小したプレビュー、SubIFD0 に Bayer RAW）**と 12032×9024 のフル解像度ペア JPEG**。 | 両方の利点を取ります。DNG は処理用に元の CFA を保持し、独立した JPEG はすばやく開けて、シャープな 100% 検査元にもなります。最終収録のデュアル保存撮影で使われたモードです。 |
| **`jpeg_only`** — JPEG のみ | 12032×9024 の JPEG を 1 つ。 | 108 MP の B2／RAW／DNG 経路、RAW 統計、SOF3、LSC、LinearRaw はバイパスされます。UI は DNG 専用コントロールをグレーアウトします。Quick Review は独立した JPEG 自体をデコードし、DNG が存在するふりを決してしません。 |

最終 Phase 5A R8 パッケージは状態機械の各状態で検証されました。一時停止を含む完全なデュアル保存経路では、実際に **217,301,072 バイトの DNG と 23,352,067 バイトのペア JPEG** が書き出されました。候補パッケージでの検証では、3 モードそれぞれで異なる Quick Review カードと、正しいギャラリー／プライベートオブジェクトを連動して削除する動作を確認しました。

### SOF3 可逆圧縮

SOF3 は [`sof3_jni.c`](app/src/main/jni/sof3_jni.c)、[`sof3_k2_core.h`](app/src/main/jni/sof3_k2_core.h)、Java ブリッジ [`ThymeSof3.java`](app/src/main/java/app/camprobe/ThymeSof3.java) から構築され、LinearRaw と一緒に `libthyme_sof3.so` へコンパイルされるネイティブ C エンコーダーです。オプトイン設定であり、非圧縮 DNG がフォールバックとして残ります。

- **可逆 predictor-1 タイリング。** ベースライン CFA DNG は **256×256 サンプルのタイル 47 × 36 = 1,692 個**に分割されます（下端は必要に応じてゼロパディング）。各タイルは差分予測と度数カウントを行い、17 種の差分シンボルに対する **適応型カノニカル Huffman 表**をタイルごとに構築して、JPEG SOF3 predictor-1 形式で符号化されます。このコーデックは非可逆 JPEG のようにノイズを捨てるのではなく、元の 16-bit サンプルを再現するように設計されています。
- **タイル単位のマルチスレッド処理。** ネイティブワーカープール（検証端末では最大 6 ワーカー）がタイルをアトミックに取得します。各ワーカーは専用の `BitWriter` と `uint16` のタイルスクラッチバッファーを再利用し、一時 RAW を読み取り専用の `mmap` 経由で読み込みます。
- **バイトスタッフィングはフォーマットの一部です。** 出力される `0xFF` ペイロードバイトの後には必ず `0x00` が続くため、圧縮されたエントロピーデータがマーカーと誤認されることはありません。エンコーダーは最終タイル長とヘッダーのみの DNG を書き出し、成功経路で 2 つ目のフルサイズ RAW テンプレートを避けます。
- **失敗時も安全です。** ネイティブ符号化が失敗するか不正なメトリクスを返した場合、アプリは途中まで作成した圧縮結果を破棄し、通常の非圧縮 DNG を書き出します。出荷される **Release** ビルドは DEBUG 専用の障害注入フックを除去していますが、フォールバック経路自体は本番コードです。
- **推定ではなく実測です。** 最終 R8 パッケージ上で、実際の 108 MP SOF3 撮影は **`THYME108_1798102153248.dng` — 96,705,103 バイト**、ペイロード **96,689,487 バイト**、スレッド **6**、フォールバック **なし**を生成しました。未圧縮 RAW16 と比べてペイロードは **2.2459× 小さく**、**55.47% の削減**です。圧縮速度はセンサーノイズやシーン内容に依存します。SOF3 は RAW アーカイブのサイズを実用的に保つための任意機能であり、すべてのフレームで固定の圧縮率を保証するものではありません。

### LinearRaw 計算パイプライン

2 つ目のネイティブパイプラインは、RAW フレームから端末上で直接計算した低解像度の **16-bit RGB DNG** を求めるフォトグラファー向けです。`linear_raw_jni.c`／`ThymeLinearRaw` に実装されています。C コアは各 RAW16 入力を帯状にストリーミングし、Java が RAW フレーム全体を保持することはありません。出力アキュムレーターはファイナライズ後に明示的に解放されます。

| モード | ネイティブ処理 | 出力 | Release 検証 |
|---|---|---|---|
| **BIN** | 単一フレームの重心整合 Bayer ビニング。2×2 は対称 4 位相補間、3×3 はオーバーラップ対称正規化を使い、右端の出力列を 2 列落とします。 | **2×2 → 6016×4512、27 MP**、**3×3 → 4010×3008、12 MP**。チャンキー RGB16 Linear DNG、固定スケール `k=64`。 | **最終 Release パッケージで BIN 2×2 を実測：** 162,866,704 バイトの DNG、ペイロード 162,865,152 バイト、6016×4512、`k=64`、1 フレーム、計算時間 ≈1.76 秒、ネイティブアキュムレーター解放済み、一時ファイルなし。BIN 3×3 はパネルとコードに存在しますが、Release の受け入れ撮影ではありませんでした。 |
| **STACK** | 選択したビニング係数での複数フレーム静的加算平均。パネルは **3 または 5 フレーム**を提供し、既定値は 3 です。 | 対応するビニングサイズの RGB16 Linear DNG。 | **Release 検証ラウンドでは再撮影していません。** 意味のある検証には、カメラが本当に静止している必要があります。 |
| **HDR** | 3 露光フュージョン（3 フレーム、ハイライトのヘッドルームメタデータを備えた重み付け RGB16 出力）。 | HDR プロファイルメタデータ付きの RGB16 Linear DNG。 | **Release 検証ラウンドでは再撮影していません。** UI に項目があることは、Release 検証を完了した証拠ではありません。 |

Linear DNG は 108 MP CFA DNG とは別の成果物です。すでにデモザイクされ、RGB16 にスケール済みなので、この経路では SOF3 圧縮されません。通常の 108 MP 撮影ではパネルを OFF に戻します。UI に 3 モードが並んでいることを、最終 Release ビルドで全モードを再撮影したという主張として読むべきではありません。

### キャリブレーションとメタデータによる非破壊マーキング

Thyme108 は RAW 現像側が撮影を解釈するために必要なデータを書き出し、画素を変える処理とメタデータだけの選択を明確に分けています。

- **レンズシェーディング補正（LSC）、任意。** `ThymeLsc` はキャリブレーション済みの元の camera0 `13×17×4` LensShadingMap を、GRBG の 4 つの `GainMap` opcode として **`OpcodeList2` にちょうど 3,908 バイト**で保持します。LSC を有効にすると、それらの opcode が CFA DNG に書き込まれます。R8 候補ビルドでは、SOF3 との併用時に `opcodeBytes=3908` を確認しました。実験的機能で既定は OFF、ニュートラルな Linear DNG 出力ではスキップされます。効果を得るには RAW 現像側が DNG GainMap opcode を解釈する必要があり、アプリは補正を Bayer の数値へ焼き込むことはしません。
- **キャリブレーション済みの色と手動ホワイトバランス。** DNG には S5KHMX のキャリブレーション（D65／6504 K と Standard Light A／2856 K）に由来する `ColorMatrix1` と `ColorMatrix2` が入ります。手動ホワイトバランスは、それらの行列を **mired 空間で補間して**ゲインのモデルを組み、CIE 白色点を行列に通して乗算し、`G=1` に正規化したうえで、色合い（tint）を緑↔マゼンタのトリムとして適用します。検証した HAL では実行時のセンサー色変換特性が取得できないため、所有するこの静的キャリブレーションを使います。アプリ内の手動 WB UI は 2000–10000 K、tint −50…+50 をカバーし、実測ニュートラルのための複数フレームグレーカードサンプリングも備えますが、万能にキャリブレーションされた光源を保証するものではありません。
- **`DefaultUserCrop` — 画素を切り取らずに構図を指定。** Pro の画幅コントロールは 4:3、3:2、16:9、65:24、1:1 を提供します。既定の 4:3 ではクロップタグを書きません。それ以外の比率では、保存 RAW 座標の RATIONAL[4] として DNG **DefaultUserCrop `0xC7B5`** を書き込みます。RAW、埋め込みプレビュー、ペア JPEG の画素はフルサイズのままで、推奨構図だけが DNG リーダーへ伝えられます。
- **`ProfileLookTable` — 焼き込まずに Look をヒントとして渡す。** “DNG lossless Look metadata” を有効にし、組み込みのプレビュー Look を選ぶと、ライターはルート IFD0 にだけ Adobe プロファイルタグ `ProfileName`、`ProfileLookTableDims`、`ProfileLookTableData`、`ProfileLookTableEncoding` を追加します。Bayer 画素は変更されず、対応する RAW 現像側が Look を非破壊で適用できます。既定は OFF です。ユーザーがインポートした `.cube` はプレビュー専用で、DNG メタデータには埋め込まれません。
- **EXIF とプライバシー制御はオプトインです。** 任意の EXIF カードは、明示的に有効化して入力した場合だけ撮影者、著作権、GPS を追加します。いずれも既定はオフです。ファイルを解釈するために必要なカメラ／露出タグは、これらの個人情報フィールドとは別に処理されます。

### 真の RAW 診断と Quick Review

- **決定論的サンプリングによる真の 10-bit RAW 統計。** RAW フレームを取得した後、`ThymeRawStats.nativeAnalyze` はパックされた RAW16 Bayer データを 6 つのネイティブワーカーで読み取り専用にマップし、265 個の値を返します。チェッカー合同条件を満たすグリッド上の **2×2 GRBG ブロック 16 個につき 1 個**をサンプリングし、選ばれた各ブロックの 4 つの物理サンプルすべてを読み取ります。検証フレームでは **108,576,768 サンプル中の 6,786,048 サンプル = 6.25%** を調べました。UI はクリップしたサンプル（公称 **≥1023**）、ゼロ値サンプルとその最長連続ゼロ長、黒レベル下限未満のサンプル（**<64**）、最小／最大／平均、および R、G、B、輝度の **64-bin ヒストグラム**を報告します。これらは取得した RAW データそのものの測定であり、8-bit プレビューからの推定ではありません。ただし診断はサンプリング方式なのでごくまれな孤立欠陥を見逃すことがあり、DNG の公開を守る RAW 整合性ゲートとは別物です。アニメーションの撮影フィードバックも、これらの最終的な数値とは独立しています。
- **カメラから離れずに使う Quick Review。** 保存するとサムネイルが更新されます。タップすると、実際のサムネイル矩形から全画面レビューへネイティブ Compose のモーフが行われます。FIT モードは DNG なら埋め込み IFD0 プレビューを、`jpeg_only` なら独立した JPEG を読み込みます。100% をタップすると、ペア／プライベート JPEG に対して **`BitmapRegionDecoder` で本物の 1:1 領域デコード**を行います。ドラッグすると別の領域が現れ、低解像度プレビューを引き伸ばすことはありません。情報カードは出力モードに応じて変わります：
  - **デュアル／RAW：** “真 10-bit RAW · 参数卡”、本物の RAW ヒストグラムと診断、ペア JPEG の情報。
  - **JPEG のみ：** “全分辨率 JPEG · 信息卡 / JPEG ONLY · 独立输出”、RAW 統計や SOF3 の主張は含みません。
  - **DNG のみ：** シングル IFD 用のプロフェッショナル向けプレースホルダー。埋め込み JPEG プレビューがないため 100% は無効ですが、DNG には引き続き真の RAW 統計が含まれます。
- **連動削除は明示的です。** 撮影を削除すると再確認のうえ、モードに応じて対応する MediaStore 行とプライベート作業コピーを削除します（DNG + JPEG + プライベートコピー、または JPEG のみの行とそのプライベートなフル解像度ファイル）。ペアのもう片方を知らないうちに消すことはありません。

## フィルタープリセットと LUT ライブラリ（v1.1.0-beta）

v1.1 はクリエイティブなグレーディングを独立した 3 番目の設定ページ「フィルタープリセット」に集約し、ビューファインダー上に任意のライブフィルターストリップを追加しました。プレビューは GPU で処理され、明示的に有効化した JPEG ベイクだけが JPEG 画素を変更します。DNG RAW16 は決してベイクされません。

<p align="center">
  <img src="docs/media/13_live_filter_strip.png" width="300" alt="実際にグレーディングされたサムネイル、強度スライダー、JPEG ベイクトグルを備えた展開状態のライブフィルターストリップ">
  <img src="docs/media/14_settings_look_presets.png" width="300" alt="オリジナルと 8 種の内蔵フィルムプリセット、強度スライダー、プライベート 3D LUT ライブラリを表示する 3 番目の設定ページ">
</p>

- **オリジナル + 8 種の内蔵フィルムルック**：オリジナル（`off`）、ビビッド、ハイコントラスト白黒、ブラックゴールド、ウォームフィルム、クールシアンネガ、フェードマット、ジャパニーズフレッシュ、ティール＆オレンジ。従来の 4 マトリクス係数はバイト単位で不変、新しいルックは控えめなキャリブレーション追加で、`ThymeLooks` が単一ソースです。
- **0–100% 強度**：内蔵ルックは恒等行列からキャリブレーション済みルックへ補間し、カスタム `.cube` は AGSL 内でオリジナルと三線形サンプリング結果を強度で混合します。0% は原画と同一。GPU プレビューと保存強度が連動し、強度変更でキューブテクスチャを再構築しません。偽色、波形、ヒストグラム、ETTR、グレーカード、真 RAW 診断は未グレーディング経路を読みます。
- **マルチ `.cube` LUT ライブラリ**：アプリ専用 `files/luts/` に保存し、原子的 `manifest.json` で管理、内部ファイル名は表示名ではなく ID から生成。システムドキュメントピッカーは複数選択とファイル単位の拒否に対応します。UTF-8、有限小数、`LUT_3D_SIZE` **2–33**、ファイル **≤4 MB**、増加する DOMAIN と `[0,1]` 内の出力を厳密に検査。**お気に入り、上下並べ替え、名前変更、再確認付き削除、選択**に対応し、選択中の LUT を削除すると即座に原画へ戻ります。旧 `files/looks/imported.cube` は一度だけ移行し元ファイルを残します。解析済みキューブ LRU は最大 16。
- **固定席のライブサムネイルストリップ**：全姿勢でビューファインダー右下に固定し、アイコンと方形カード内容だけをその場で回転。展開すると実際に色処理されたサムネイル、強度スライダー、ベイクカプセルを表示します。オフスクリーンの多段マスクで**左右両端をソフトにフェード**し、内側パディングを保持します。可視カードだけをオフメインで、オンデマンドの単一未処理プレビューから描画。ネイティブ間隔 140 ms、UI は可視バッチを最短 180 ms 間隔で受理します。各カードは最新の不変ビットマップを表示する 1 つの `Image` のみを持ち、退出層のディゾルブ、透明度リセット、毎フレームのスケールパルスはありません。置換された公開済みビットマップは GC が安全に回収し、タイマーによる `recycle` は行いません。折り畳み・一時停止中はサンプリングせず、撮影/結果ヒントや非正向き偽色はストリップを閉じます。ジャイロ警告はロックしません。mono108 がプレビューを所有する間はカラーストリップのサンプリングを止め、RAW 制御中と案内します。
- **JPEG 専用ネイティブ C `-O3` インプレースベイク**：`jpeg_only` または `dng_jpeg` のペア JPEG だけに、撮影時スナップショットのルック・強度・LUT を適用します。`look_bake_jni.c` は同じ `libthyme_sof3.so` に **`-O3`** で組み込まれ、最大 8 スレッドが 2×2 クロマブロック単位で呼び出し側所有の 12032×9024 NV21 をインプレース更新。フルフレーム ARGB もフレームサイズのネイティブスクラッチもありません。実機 108MP で Java ヒープ増分 **5.035–8.805 MB（約 5–9 MB）**、ネイティブ変換+JPEG エンコード約 **2.84–4.06 s**。DNG RAW16 と埋め込み IFD0 プレビューは独立した未グレーディングバッファから書かれ、ベイク済み DNG の RAW16 payload は保持 RAW16 一時ファイルとバイト単位で一致、埋め込みプレビューは原色のままペア JPEG だけがウォーム調を持ちました。ベイク失敗時は原色 JPEG にフォールバックし DNG を破棄しません。

v1.1.0-beta の追補では、横画面の optical R/P 読み取り板を **111u** へ内側に移動して raw-stack マーカーとの正のクリアランスを確保し、実 `gyroWarn` がフィルターストリップを塞いだり強制収納したりしないよう修正し、上記の単一画像・GC 回収方式でサムネイルのちらつきを除去しました。7.4 s の実機 screenrecord で黒フレームや輝度崩壊はなく、修正後の新規 RenderThread クラッシュもありません。

## 108MP モノクロ Linear DNG（v1.2.0-beta）

> **これは S5KHMX Bayer CFA から線形領域で合成した単チャンネル・モノクロ Linear DNG であり、CFA を持たないハードウェア・モノクロセンサーの出力ではありません。** 物理センサーは従来どおり 12032×9024 GRBG RAW16 モザイクを取得します。mono108 は計算 RAW の第 5 モードで、通常の CFA DNG 経路を置き換えず、**27MP/12MP の BIN・STACK・HDR は引き続き 3 チャンネル・カラー RGB16 LinearRaw**です。

<p align="center">
  <img src="docs/media/15_mono108_panel.png" width="300" alt="中性・イエロー・オレンジ・レッド・グリーンの 5 種光学フィルターと完全な合成声明を表示する計算 RAW の mono108 パネル">
</p>

### 線形合成と 5 種の光学フィルター重み

mono108 は単一フレームです。ネイティブコアは重なり合う **256 行バンド**、上下 2 行の補間ハロー、左右クランプ、`pread` 行ウィンドウ、最大 8 スレッドで元の RAW16 を読みます。各 Bayer サイトから実際の `linearBlackR/G/B` を差し引き、線形領域で厳密な **5×5 Malvar-He-Cutler デモザイク**を行い、実行時 CFA（実測 GRBG）に従いチャンネルを選択。`AsShotNeutral` の逆数ゲインと正規化した光学フィルター重みを混合し、`scaleK=64` で `uint16` に量子化、`scaledWhite=61376`。同時に存在するのは補正済み float バンド 1 本、モノ `uint16` バンド 1 本、1 行スクラッチのみで、実測作業セット **18,701,888 bytes**。全画面 float×3/RGB アキュムレータはなく、Java ヒープに全 RAW フレームを保持しません。

| フィルター | 意味 | 正規化 R/G/B 重み |
|---|---|---|
| `neutral` | Rec.709 系の全色中性 | 0.2126 / 0.7152 / 0.0722 |
| `yellow` | イエローフィルター | 0.42 / 0.55 / 0.03 |
| `orange` | オレンジフィルター | 0.65 / 0.34 / 0.01 |
| `red` | 赤フィルターのドラマチックな暗空モノクロ | 0.85 / 0.14 / 0.01 |
| `green` | 緑フィルターのポートレートモノクロ | 0.12 / 0.80 / 0.08 |

選択した重みは GPU モノクロプレビューと合成 DNG の両方を駆動し、ペア JPEG と IFD0 プレビューは正確な中性グレーに固定されます。カラーフィルター/Look メタデータはこの経路に入らず、mono108 を離れると以前のカラー事前表示ルックへ戻ります。

### DNG コンテナ、タグ、SOF3

出力は 12032×9024 の単体 DNG 1.4 LinearRaw です。**`SamplesPerPixel=1`、`BitsPerSample=16`（スカラー）、`PhotometricInterpretation=34892 (LinearRaw)`、`PlanarConfiguration=1`、`BlackLevel=0` スカラー、`WhiteLevel=61376` スカラー**、圧縮は 1（非圧縮）または 7（SOF3）。**CFA/Bayer メタデータは書かず、OpcodeList2、ColorMatrix、AsShotNeutral、ForwardMatrix、ProfileLook/ProfileName を含みません**。Orientation、クロップ、任意で有効化した EXIF/Artist/Copyright/GPS は保持します。Bayer LSC opcode や色マトリクスも書きません。

SOF3 は **1692 個の単成分 256×256、16-bit predictor-1 タイル**（47×36、右/下パディング）で、コーデック設計上ロスレスです。217,153,536 B の非圧縮ペイロードに対し、実撮影の neutral チャートはペイロード **145,073,481 B で 33.19% 減**、カラー卓上シーンの neutral/red/green は **139,012,893 / 139,761,495 / 139,244,724 B で 35.98% / 35.64% / 35.88% 減**。DNG ファイルは neutral チャート 145,259,033 B、カラーシーン 139.17–139.92 MB。実機で非圧縮合成 2.63 s、SOF3 合成+エンコード 4.04–5.88 s、Java ヒープ増分 3.49–10.09 MB、いずれもネイティブ 8 スレッドです。

### 独立デコードと実測フィルター応答

実撮影 5 件は neutral 非圧縮チャート、neutral SOF3 チャート、カラー卓上シーンの neutral/red/green SOF3。**LibRaw 0.22.2（rawpy 0.28.0）**はすべて `RawType.Flat`、`num_colors=1`、raw 形状 `(9024,12032) uint16`、postprocess 後 `(9024,12032,1)` の真の単チャンネル。**darktable 5.6.2 は 5/5 すべて書き出し成功**。darktable の PNG は RGB コンテナですが、チャンネル差は最大 1/255（平均範囲約 2.7e-5、1/255 を超える画素 0）で、出力丸めによるもので原データに色はありません。ペア JPEG と埋め込み IFD0 プレビューはすべて正確な `R==G==B`、最大チャンネル範囲 0、Orientation は RAW と一致。100% チャートクロップは実センサー粒状と連続したエッジを示し、Bayer チェッカーボードはありません。

<p align="center">
  <img src="docs/media/16_mono108_filters_compare.png" width="100%" alt="同じカラー卓上シーンを LibRaw でデコードした mono108 の中性・赤・緑の比較。赤は青い模型を暗くし暖かいピンクのヘッドホンを明るくし、緑は青の階調を保つ">
</p>

neutral/red/green は別々の実撮影フレームなので、各フレームを同じフレーム内の中性壁 ROI で正規化して比較しました。neutral に対し、赤フィルターは青い模型 ROI **−31.30%**、ピンクのヘッドホン **+14.22%**、緑フィルターは青い ROI **+5.57%**、黄色いマウスは小さな変化でした。これは順次撮影フレームの壁正規化した相対 ROI 傾向であり、**認定グレーカードによる絶対色度測定ではありません**。

<p align="center">
  <img src="docs/media/17_mono108_detail_100pct.png" width="520" alt="neutral SOF3 モノクロ撮影の中心 1000×1000 ネイティブ画素を無縮小で切り出し、連続するチャートエッジと実粒状を示し Bayer チェッカーボードはない">
</p>

上の 100% チャートクロップは **1000×1000 ネイティブ画素をリサンプルせず**表示しています。リポジトリ容量のため文書用コピーは 128 階調グレーパレットに圧縮しています。非圧縮と SOF3 の neutral チャートは同じターゲットの別撮影であり（Pearson r 0.9997367、MAE 0.729/255）、同一フレームの bit-exact コーデック比較ではありません。

## オーガニックフィルムグレイン（v1.3.0-beta）

**v1.3.0-beta / versionCode 22** は任意のフジ調・純輝度オーガニックフィルムグレインを追加します。設定の第 3 ページ「滤镜预设」に「胶片颗粒」カードがあり、強度 **オフ／弱／強**、粒の大きさ **細／粗**、独立した **JPEG にグレインを焼き込む**スイッチを備えます。右下フィルターストリップのレイアウトは不変、Pro の Look 要約はグレイン ON のときだけ `· 颗粒 弱/强` を付記します。**DNG RAW16 画素と DNG IFD0 プレビューは常に 100% グレインなし**で、JPEG のみに書き込みます。

- **共通モデル**：回転した 3 層の 2D Simplex ノイズ（等辺三角格子・動径カーネル）が旧 2 層方格 value noise を置換しました。周波数は短辺 `min(w,h)` あたり、細 **1400 / 2300 / 3550**、粗 **750 / 1250 / 1950**、重み **0.50 / 0.38 / 0.28**、正規化ゲイン **1.635**。3 層の回転・オフセット・salt は `(0.94275467,0.33348709)/(11.3,47.9)/0.0`、`(-0.30901699,0.95105652)/(73.7,19.1)/0.61803399`、`(-0.80901699,-0.58778525)/(37.1,91.7)/0.38196601`。斜交 `F2=0.36602540378`、`G2=0.21132486540`、核 `q=max(0,0.5-r²)`、`w=q⁴*16`。旧 `fract(fu*0.1031)` と `(px-2.23029)*(py+2.27309)*80.61391` は完全削除。`grain_hash(ix,iy,s)` は C と `GRAIN_AGSL` で行単位同型の純浮動小数 2 巡クロスハッシュ：`a=fract(ix*.3183099+iy*.3678794+s*.2718282)`、`b=fract(ix*.1732051-iy*.2236068+s*.4142136)`、`c=fract((a+1.618034)*(b+2.718282)*17.31)`、`a2=fract(a+c*7.13+b*3.71)`、`b2=fract(b+c*11.37+a*5.19)`、返値 `2*fract((a2*b2+c)*43.7585)-1`。層ごとの `s=fract(seedf*1021+salt)` で float32 の隣接 seed 0/1 も明確に異なります。`uint`・`sin`・格子表・`malloc`・呼び出し毎の scratch はなく **O(1)・ヒープ 0 バイト**。振幅は弱 **5.0/5.2**、強 **11.5/12.0**、非対称 BT.601 Y 重みは不変です。
- **ネイティブベイクと GPU プレビュー**：`look_bake_jni.c` と `GRAIN_AGSL` は同じ 3 層動径 Simplex 核・クロスハッシュ・重み・ゲイン・seed 写像を共有します。mode 2 は Y のみ書き換え U/V を読み書きせず、mode 0/1 は行列／`.cube` グレード後の輝度へ同じ差分を融合し mono108 グレースケールにも適用します。DNG RAW16 と IFD0 プレビューはグレイン核を通りません。`GRAIN_JPEG_BAKE` は elapsed/native/encode、`heapDeltaMB`、`uvUntouched`、`dngUntouched=true` を記録し、ネイティブログは `grainStateless=1 grainAllocBytes=0` を保持します。API 33+ プレビューは固定 seed `0x108A53`、API 29–32 はグレインプレビューを明示的にオフにします。
- **永続化とプリセット**：`grain_strength`（既定 off）、`grain_size`（既定 fine）、`grain_bake_jpeg`（既定 false、`look_bake_jpeg` と独立）を追加。schemaVersion=1 プリセットの任意フィールドで、旧バックアップも有効、新規書き出しは 47 フィールドです。
- **Mi 10S 実測（Debug v1.3.0-beta）**：`v110test:grain` は **17/17 PASS**。mode 2 の U/V バイト差 **0**、中間調デルタ標準偏差は強・細 **4.115**、強・粗 **4.286**、暗部 Y=10 **0.566**、ハイライト Y=240 **0**、平均 **−0.0057**。弱<強の分散単調、同一 seed はバイト再現可能、別 seed は変化。新たな隣接 seed 硬性検査では seed 0/1 が **244,937 / 262,144** 画素で異なり最大 |Δ|30。新たな 512×512 中間調 2D FFT 硬性検査では強・粗の 8 方向異方性 **1.3246**（上限 2.2）、lag≥32 の正規化自己相関最大絶対値 **0.00989**（上限 0.08）、強・細は **1.1662 / 0.00920**。厳密な 12032×9024 強・粗 ROI std **4.309**。ネイティブログ **41** 件すべて `grainStateless=1 grainAllocBytes=0`。実機 108MP q95 `jpeg_only` は強・粗 native **8,294 ms**、encode **1,329 ms**、合計 **16,128 ms**、`heapDeltaMB=17.193`；強・細 **7,522 / 1,447 / 14,987 ms**、**15.504 MB**；弱・粗 **7,419 / 1,343 / 14,137 ms**、**14.965 MB**。5 回の実 108MP ベイクで native **6.49–8.29 s**、Java `heapDeltaMB` **13.16–17.90 MB**。後者は長時間 CPU ベイク中の Java ヒープ変動で、ネイティブグレイン割当ではありません（記述子はスタックのみ、`grainAllocBytes=0`）。GPU `agsl_grain_only` は **29.79 fps**、`grainError=""`。同 ROI 800×800 壁 FFT 異方性は強・粗 **1.320→1.191**、強・細 **1.267→1.186**、弱・粗 **1.373→1.297**。保守者が最前面ウィンドウで 100% 強・弱対照を目視し承認しました。

## SpektraLab 連携とスペクトルフィルム LUT パック（v1.3.0-beta）

### Quick Review → SpektraLab 外部ダークルーム

Quick Review の既存 3 操作の下に、フラスコアイコン＋**「用 SpektraLab 冲洗」**の全幅 Material 3 ピルを 1 本追加しました。実 DNG レコード（`dngUri` 非空かつ `jpeg_only` でない）でのみ有効、JPEG のみでは灰色の **「仅 DNG 支持外部暗房冲洗」**となり何も起動しません。Manifest の変更は `<queries><package android:name="app.spektralab" /></queries>` の追加だけで、権限、exported Activity、FileProvider、loopback 限定の network security config は不変です。

タップ時は `Intent(ACTION_VIEW)` に `setPackage("app.spektralab")`、`setDataAndType(Uri.parse(dngUri), "image/x-adobe-dng")`、`FLAG_GRANT_READ_URI_PERMISSION` を設定。厳密な DNG MIME で `resolveActivity` が空なら `image/*` を再試行し、`ActivityNotFoundException`／`SecurityException` を捕捉します。どちらも不可ならテーマ付き M3 ダイアログで **「未安装 SpektraLab（包名 app.spektralab），安装后即可一键传送 108MP DNG 进行物理光谱显影」**と案内します。`onClose` は呼ばないため、QuickReview の戻る・閉じる・連動削除は維持されます。SpektraLab **v1.7.4t** 導入済みの Mi 10S で実ログは `SPEKTRA_LAUNCH result=launched action=android.intent.action.VIEW package=app.spektralab type=image/x-adobe-dng data=content://media/external/images/media/1000070404 flags=0x1 grantRead=true`。MIUI のアプリ連携確認後、SpektraLab `MainActivity` が前面に出て撮影した PC デスクのサムネイルを表示しました。戻ると QuickReview のレコードと通知はそのまま残り、元 DNG の SHA-256 は不変（`52663527…f4fc6a`）。本作業で第三者の APK をダウンロード・インストールしていません。

### 読み取り専用 spektrafilm スペクトルパック（CC BY-SA 4.0）

APK には **Andrea Volpato** の [spektrafilm](https://github.com/andreavolpato/spektrafilm) からオフラインで決定論的に焼いた 8 本の `.cube` 派生作品を内蔵します。上流 commit は **`3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`**（spektrafilm 0.3.4）。上流はプロファイル／LUT／直接派生作品を **CC BY-SA 4.0** で公開しており、原文 `SPEKTRAFILM_LICENSE.txt` をバイト単位で [`LICENSE-SPEKTRAFILM.txt`](LICENSE-SPEKTRAFILM.txt) としてリポジトリ直下と `app/src/main/assets/luts/` に配置しました（SHA-256 `7a492239d6c6dd419f5ab730e43501bf7c2bcf6465003ca1f89ee62854f6b7e3`）。[`NOTICE`](NOTICE) に作者、出典、commit、変更、そしてオリジナルコード／アートの GPL-3.0 と本アセットパックの CC BY-SA 4.0 の区別を明記しています。上流ソースは同梱しません。

| 安定した内蔵 id | 短名 | フィルムと処理 |
|---|---|---|
| `builtin_fuji_provia_100f` | Provia | Fujifilm Provia 100F リバーサル — 直接透過スキャン、**ネガ印画紙不使用** |
| `builtin_fuji_velvia_100` | Velvia | Fujifilm Velvia 100 リバーサル — 直接透過スキャン、**ネガ印画紙不使用** |
| `builtin_fuji_pro_400h` | 400H | Fujifilm Pro 400H ネガ → Crystal Archive Type II |
| `builtin_fuji_c200` | C200 | Fujifilm C200 ネガ → Crystal Archive Type II |
| `builtin_kodak_portra_400` | Portra | Kodak Portra 400 ネガ → Endura Premier |
| `builtin_kodak_vision3_250d` | 250D | Kodak Vision3 250D ネガ → Kodak Vision 2383 |
| `builtin_kodak_gold_200` | Gold | Kodak Gold 200 ネガ → Endura Premier |
| `builtin_kodak_vision3_500t` | 500T | Kodak Vision3 500T ネガ → Kodak Vision 2383 |

8 本すべて **25×25×25**、**display-referred sRGB 入力 → sRGB `[0,1]` 出力**、`1lut`、`stops_above_midgray=3.0`、`cam16ucs` 出力色域圧縮、`DOMAIN_MIN 0 0 0`／`DOMAIN_MAX 1 1 1` です。sRGB CCTF のデコード／エンコードは上流エクスポーターが担当します。encoded-SDR 向け上流既定 `auto`（4.0 stops）は標準スチルで白っぽく見えたため、平均輝度を源画像に近づけつつフィルムの分離を保つ 3.0 を採用しました。上流 GUI はポジに `io.scan_film=True` を設定しますが、本 commit の CLI builder は常に印画紙工程を通るため、オフライン焼成スクリプトはその工程選択だけを上書きします。リバーサルはフィルム直接スキャン、ネガは対応印画紙です。上流の数値 LUT 行はそのまま保持し、正確な来歴のためコメント／TITLE のみ書き換えました。再現スクリプト、commit、ライセンスハッシュ、各フィルムのパラメーターはエビデンスに、実行時の読み取り専用マニフェストは [`app/src/main/assets/luts/manifest.json`](app/src/main/assets/luts/manifest.json) にあります。

### 統合と実測

- **既存パイプラインを再利用し、エンコーダーを重複させない。** `ThymeLutLibrary` は APK アセットのマニフェストを先に読み、未変更のプライベート `files/luts/` ユーザーライブラリより前に内蔵項目を並べます。内蔵読み込みも 16 表上限の LRU `readCubeCached`、`renderLutStripPreview`、`CUBE_AGSL` GPU プレビュー、`nativeBakeCube`／`nativeBakeCubeGrain` を通るため、0–100% 強度、融合 O(1) グレイン、JPEG ベイクが自動で使え、第二のエンコーダーはありません。キャッシュミス時にアセット長と SHA-256 を検証します。`builtin_*` は予約接頭辞で、リネーム、お気に入り、移動／並べ替え、削除は拒否されます。ユーザーの import／編集／並べ替え／削除は不変です。プリセット JSON の `activeLutId` は既存の復元検査をそのまま使い、存在する `builtin_*` は復元、欠落／未知は `off` にフォールバックします。
- **順序と UI。** 展開ストリップは **原画 → 8 つの内蔵行列 → 8 本のスペクトルフィルム → ユーザー `.cube`**、短名は `Provia / Velvia / 400H / C200 / Portra / 250D / Gold / 500T`。`SettingsLookPage` に 4 列のコンパクトな **「光谱胶片预设 · spektrafilm · CC BY-SA 4.0」**カードを追加し、作者・リポジトリ・ライセンスを表示、タップで選択でき、強度・グレイン・JPEG ベイクは従来どおりです。
- **オフライン色評価。** 合成 ColorChecker 24、宇宙飛行士の肌、屋外建築／青空、コーヒーデスクの標準 sRGB 画像で確認。Provia は中立、Velvia は Provia より明らかに高彩度で青が深く、Pro 400H は涼しく青緑寄り、Portra／Gold は肌と金色が暖かく、Vision3 250D は暗めで青暖色の映画的バランスでした。ColorChecker では 8 本すべて **真黒クリップ 0／白クリップ 0**、実写でも白飛びクリップなし。Vision3 の暗部トゥは元から黒い背景の一部を締めますが、反転ミスではなく低キーなフィルム応答です。比較ボードはエビデンス `crops/` にあります。
- **ビルドと実機。** 最終署名パッケージは `clean assembleRelease --console=plain`（R8、リソース縮小、`lintVitalRelease`、`buildThymeSof3 -O3`）で生成され **6,198,023 bytes**、SHA-256 `3670881fb9b2efb9e74c9650bf8cc98400dba1c9a9b198d64e788c4edbb8e644`。Release は単一 `classes.dex` **3,205,120 bytes**、16,477 strings、デバッグヒット **0**、本番マーカー **45**、`nativeDebugProp` はちょうど **1 箇所**。`lib/arm64-v8a/libthyme_sof3.so` は **89,488 bytes**、SHA-256 `d49490fd534daaff511a3551f39cd88cb6b60c9059b65a317dc9cbae882db76c`。8 本の cube・manifest・license はソースとバイト一致（license `7a492239…f6b7e3`）。内蔵 **8/8**、厳密解析/LRU/読取専用拒否、キャッシュ **24/24**、グレイン **17/17**、LUT **34/35**（唯一の未通過は旧 fixture 欠如）。
- **最終グレイン／QuickReview 証明。** Debug Mi 10S 実写と保守者承認済み 100% 対照板は `v130_grain_simplex_fix` にあります：強・粗、強・細、弱・粗 `jpeg_only`、DNG＋ペア JPEG、BIN3 SOF3 Linear DNG。通常 DNG は RAW16 payload **217,153,536 bytes**（SHA-256 `7dc28d82…e14668a`、ゼロサンプル **0**、最大 **1023**）と未グレード **197,250-byte** `yuv_fast` 1504×1128 IFD0 プレビューを保持し、27,154,903-byte ペア JPEG だけが強・粗グレインを持ちます。BIN 3×3 + SOF3 QuickReview は `RGB16 chunky · SOF3 ON · 1.40× · 省 28.4%`、`LINEAR DNG · 51.79 MB · 1.40× storage`、`来源 paired_jpeg_fallback · 配对 JPEG 缩放预览 1128×1504` を表示し黒画面になりません。Linear DNG は **51,786,690 bytes**、4010×3008 RGB16、compression 7、photometric 34892、192 tiles / payload 51,783,602 bytes、ペア JPEG 29,296,939 bytes。

## アーキテクチャ

| レイヤー | 主なパス | 責務 |
|---|---|---|
| **ホストとエントリー** | `app/src/main/AndroidManifest.xml`、`ComposeCameraActivity.java` | エクスポートされた縦向きランチャー `app.thyme108.compose`。Camera2 プレビュー上の透過ネイティブ Compose View、Java のスプラッシュ View、ライフサイクル、ジャイロスコープ、レビューホスト。 |
| **カメラエンジン** | `app.camprobe.LegacyActivity`、`ThymeExposureController`、`ThymeB2Bridge`、`ThymeDngWriter`、`ThymeDngMetadata`、`ThymeRawStats`、`ThymeSof3`、`ThymeLinearRaw`、`ThymeWbCalib`、`ThymeLsc` | プレビューと静止画撮影、手動／自動露出の監視、保護された sysfs スーパーバイザー、RAW ブリッジ、DNG パッケージング、キャリブレーション、ネイティブコーデック、診断。 |
| **安定した Java 契約** | `app/src/main/java/app/thyme108/compose/bridge/CameraBridge.java`、`NativeCameraBridge.java` | 48 メソッドの純 Java カメラ契約と、その 193 キーの `poll()` スナップショット互換サーフェス。Kotlin UI は Camera2 を所有せず、この契約を観測します。 |
| **Compose UI と状態** | `app/src/main/kotlin/app/thyme108/compose/`（`CameraShellHost`、`bridge/CameraState`、`ui/camera`、`ui/settings`、`ui/review`、`ui/theme`） | Material 3 Expressive のカメラ画面、パラメータールーラー、オーバーレイ、ドロワー、ライブフィルターストリップ、3 ページ設定（カメラ／Pro／フィルタープリセット）、Quick Review、6 テーマ、モーション。`CameraState` は `CameraBridge.poll()` の読み取り専用型付きビュー。 |
| **ネイティブコーデック** | `app/src/main/jni/sof3_jni.c`、`sof3_k2_core.h`、`linear_raw_jni.c` | Gradle 時に `buildThymeSof3` が `libthyme_sof3.so` へビルド。SOF3 タイルエンコーダー、LinearRaw のストリーミング bin／stack／HDR、RAW 解析。ビルド済み `.so` は追跡されません。 |
| **Release ガードレール** | `app/build.gradle.kts`、`app/proguard-rules.pro`、`res/raw/keep.xml`、`res/xml/network_security_config.xml` | バージョン、任意の外部署名、R8 のコード／リソース縮小、JNI／リフレクションの keep ルール、動的スプラッシュの keep ルール、ループバック限定の平文通信ポリシー。 |

デザイントークンは一つのシステムに従います。実ウェイト 400／700 のセリフ体 `FontFamily.Serif`、変化する測定値のための `tabularNums()`、6 つのダークトーナルパレット、共有される遅い空間／エフェクトスプリングです。コールドスタートのスプラッシュは意図的に独立した Java `View` トラックで、Compose のモーションスキームには依存しません。

## この Beta でできること

**RAW がプロダクトの中心であり、その周囲にカメラ UI 全体が組み立てられています。** この表は主要な機能グループを実際のスクリーンショットに対応づけます。スクリーンショットは本物の UI 状態を 1 つ示すもので、説明に挙げた選択可能な設定をすべて写しているとは限りません。

| 領域 | 機能 | 参照 |
|---|---|---|
| **コールドスタートスプラッシュ** | 独立した Java スプラッシュ。カメラ開口部の `raw` エンブレムがフェードインし、イタリックのセリフ体 `Thyme` ワードマークがブラシマスクで一字ずつ現れ、エンブレムが縮小して着地したワードマークへ飛んで整列します。その後、表示中かつレジューム中は控えめな FlowingPlate のシマーが流れます。スプラッシュ速度は調整可能で、通常のシマーは DEBUG フックではありません。 | `00` |
| **メインファインダー** | ネイティブ Compose の下で動く Camera2 ライブプレビュー。上部のフラッシュ／測光／メニュー、ファインダーガイドとレティクル、RAW／WAVEFORM／水準器のフィードバック、下部 5 つのパラメータースロット（`WB`、`F`、`S`、`ISO`、`EV`）、M/A モード、タイトな 2 層ハローをまとったフラットシャッターリング、下部の `Thyme` シグネチャー。パラメータースロットは該当箇所でダブルタップによりリセットできます。全手動露出では EV は読み取り専用です。 | `01`、`05`、`06` |
| **フラッシュと測光** | 4 つのフラッシュ UI モード — オフ、オート、静止画 1 回フラッシュ、トーチ — を左上のグリフから循環します。3 つの測光モード — 平均、中央重点、スポット — は上部中央のコントロールでそれぞれ異なるレティクルを持ちます。 | `01`（ライブ状態の一例） |
| **電子水準器** | 実際のデバイス回転センサーに駆動される、任意の 2 軸ロール／ピッチ水準器。丸いダイヤルとコーナーブラケットの精密光学スタイル、またはミニマルな水平線スタイルを選べ、水平付近では穏やかな色でロックします。最終 Release は注入した傾きではなく、ライブの R/P 読み取りで検証されました。 | `01` |
| **よく使うツールページ** | ページ式ドロワーに設定、**6 種類のリファレンスグリッド**（オフ、三分割、黄金比、対角線、中央十字、九分割＋十字）、タイムドバーストと AEB の設定、出力モードの循環、フォーカスピーキング、露出オーバー警告のゼブラを搭載。タイムドバーストは 3／5／10／∞ 枚、間隔 0／3／5／10／30 秒。AEB は 3／5 枚、±0.5／±1／±2 EV を提供します。表示されているカードは設定画面であり、Phase 5A の最終動画は、撮影用に設定できるすべてのモードを実際に実行したとは主張していません。 | `02`、`03` |
| **クイックツールページ** | Common から Quick へスワイプまたはタップすると、電子水準器、MF 拡大鏡、偽色、波形、SOF3 可逆圧縮、LSC 補正、手ぶれ注意、Root のバックライトオフと充電制限をワンタップで操作できます。JPEG のみでは DNG 専用項目が自動的に無効になります。 | `04` |
| **露出モニタリング** | 読み取り方向 4 方向に応じて配置が変わる、6 ゾーンの Rec.709 偽色 IRE 凡例と、0／25／50／75／100% IRE 目盛り付きのライブ輝度波形カード。どちらも水準器や MF ルーペとファインダーを共有できます。偽色をオンにするとゼブラは一時的に退き、フォーカスピーキングの描画は最上位に残ります。 | `01`、`05` |
| **マニュアルフォーカスツール** | `F` ルーラーをドラッグすると、リースで保護されたプレビュー ROI から取り出した **見かけ倍率 3.33× の中央拡大ルーペ**を表示でき、指を離すとほどなく引っ込みます。保存 RAW をクロップするのではなく、表示の補助です。全幅フォーカスルーラーは被写界深度を推定し、無限遠でのスクリーンショット状態では琥珀色のダイヤモンドが `景深 3.21m–∞ · ◆超焦距3.21m · 估CoC≈0.0083mm` とインラインで表示されます。DOF は光学上の推定値であり、シーンの実測値ではありません。 | `05`、`06` |
| **計算 RAW パネル** | その場でモーフするパネルから OFF／BIN／STACK／HDR、BIN 係数 2×2·27MP または 3×3·12MP、スタックフレーム数を選べます。前述のネイティブ LinearRaw への入口です。最終 Release の実測は BIN 2×2 のみで、STACK3／HDR は再撮影していません。 | `02` |
| **Quick Review** | 実際のサムネイル矩形から全画面へ広がるネイティブ Compose オーバーレイ。FIT プレビュー、読み込み状態、その後の 100% 領域検査とフル解像度 JPEG のパン。出力モードを認識する 3 種の情報カード、連動削除、そして任意の **用 SpektraLab 冲洗**（`ACTION_VIEW`＋`content://`＋読み取り専用許可で実 DNG を送る。JPEG のみでは灰色の DNG 専用ヒント）。 | `07`、`08`、`10`、`12` |
| **外観と 3 ページ設定** | カメラ設定／プロ制御／フィルタープリセットの 3 タブ。6 つのダークパレット — **Iris 鸢尾、Lagoon 潮汐、Graphite 石墨、Pine 松针、Ember 赤陶、Blueprint 蓝图** — が UI 全体を染め替えます。モーションは `expressive ↔ standard` と `fast / medium / slow` を永続化し、スプラッシュ速度は別設定です。 | `09`, `14` |
| **プロ仕様コントロール** | Blueprint テーマの Pro ページには、フレームマーク、偽色／波形、プレビュー Look（B&W、暖色／寒色フィルム、マット、対応 API でのカスタム 3D LUT。いずれもプレビュー専用）、オプトインの DNG Look メタデータ、手動キャリブレーション WB＋グレーカードサンプリング、AWB-L、AE-L、独立測光、最低シャッター速度、セミオート ETTR ハイライト保護、ジャイロ手ぶれ注意、三脚安定判定シャッター、フォーカスブラケット、計算 RAW があります。実装済みの全コントロールが最終 R8 パッケージで個別に再検収されたわけではありません。制限を参照してください。 | `10` |
| **プリセットと SAF** | C1–C3 に名前付きパラメータープリセットを保存します。Pro 設定では Android のシステムドキュメントピッカーを通じて厳格な `schemaVersion=1` JSON として書き出し、再び読み込めます。Phase 5A ではリセット後の実 C3 を往復させ、取り込んだパラメーターが書き出した JSON と一致し、現在のカメラ状態が変わらないことを確認しました。バックアップは平文 JSON で、署名や暗号化された秘密情報ではありません。 | `03`、`10`（入口） |
| **Root 実験ツール** | オプトインスイッチは 2 つだけです。**露光中のバックライトオフ**と**低温時の充電制限**。それぞれ ON にするには、目的、正確な sysfs ノード、復旧方法を説明するテーマ付き確認ダイアログが必要です。キャンセルや失敗時は OFF のままです。OFF にするのに UI 確認は不要です。 | `11` |
| **ジャイロスコープ補助** | 任意の手ぶれ注意は、有効かつレジューム中の間だけ `TYPE_GYROSCOPE` を監視し、角速度のしきい値をシャッター時間に応じて調整し、ポーズ時に登録解除します。別の三脚安定判定シャッターは、撮影前に安定した保持を待ちます。Phase 5A は最終 Release で register → pause/unregister → resume/callbacks を検証済みです。最終用の琥珀色の手ぶれ警告写真は専用には撮影していません。 | `01`、`04`（機能タイル） |

ツール内で見える追加のファインダー補助として、**フォーカスピーキング**（オフ／MF のみ／常時、4 色と 3 感度）と**露出オーバー警告のゼブラ**（90／95／98% しきい値）があります。ゼブラは明示的に 8-bit プレビューのハイライト警告で、通常は真の RAW が 1023 でクリップする前に反応します。最終判断には撮影後の真の RAW 診断を使ってください。任意の 2／5／10 秒セルフタイマー、音量キーシャッター、触覚プロファイル、カメラ状態の保存、診断ログの書き出しは、実装済みの設定として Settings にありますが、上記で個別に紹介してはいません。

## スクリーンショットツアー

以下の画像はすべて、モックアップではなく実際のプロジェクト撮影です。ドキュメントを軽く保つため、**480×1040、256 色最適化 PNG** として [`docs/media/`](docs/media) に保存されています。バナーは別に合成した 1440×460 PNG で、公式の RGBA カバー原画は [`docs/media/camera_raw_s2_final_transparent.png`](docs/media/camera_raw_s2_final_transparent.png) として保存されています。

<table>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/00_splash_icon.png" width="280" alt="最終 Release 動画の 0.95 秒時点のフレーム。黒地にカメラ開口部の RAW エンブレムと手書きされ始めた Thyme の最初の文字"><br><strong>00 · コールドスタートスプラッシュ</strong><br>最終修正版 Release 動画の 0.95 秒からデコードした、RAW エンブレムとブラシで現れ始めた最初のストローク。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/01_home_viewfinder.png" width="280" alt="カメラテストチャートに重なるメインファインダー。波形、RAW DNG バッジ、電子水準器、パラメータースロット、シャッターハロー、Thyme シグネチャーを表示"><br><strong>01 · メインファインダー</strong><br>ライブプレビュー、波形カード、RAW モードバッジ、ロール／ピッチ水準器、5 つのスロット、タイトなシャッターハロー。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/02_raw_compute_panel.png" width="280" alt="ファインダー上に展開された RAW 計算パネル。OFF、BIN、STACK、HDR と BIN 係数の選択肢を表示"><br><strong>02 · 計算 RAW パネル</strong><br>OFF／BIN／STACK／HDR と 2×2·27MP／3×3·12MP を選べる、その場で開くパネル。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/03_drawer_common_burst.png" width="280" alt="よく使うツールドロワー。タイマー選択肢、6 種類のグリッドとツールタイル、展開されたタイムドバースト／AEB 設定を表示"><br><strong>03 · よく使うツールとバースト／AEB</strong><br>読みやすいタイル、グリッドショートカット、タイムドバーストカード、AEB タブ、Pro クイックチップ。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/04_drawer_quick.png" width="280" alt="クイックツールページ。水準器、MF ルーペ、偽色、波形、SOF3、LSC、手ぶれ注意、Root ツールの 9 タイルを表示"><br><strong>04 · クイックツールページ</strong><br>Common からの実際の横スワイプで到達。露出、フォーカス、Root 項目をワンタップで操作。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/05_false_color_waveform_loupe.png" width="280" alt="6 ゾーンの偽色凡例、波形、3.3 倍のフォーカスルーペ、電子水準器を重ねたファインダー"><br><strong>05 · 偽色、波形、MF ルーペ</strong><br>露出モニタリングと 3.33× フォーカス拡大鏡を水準器と同時に表示可能。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/06_focus_ruler_hyperfocal.png" width="280" alt="ファインダー下の全幅フォーカスルーラー。琥珀色の被写界深度帯と、キャプション付きの過焦点距離ダイヤモンドを表示"><br><strong>06 · フォーカスルーラーと過焦点マーカー</strong><br>琥珀色の DOF 帯、インラインの ◆、実演状態での推定過焦点距離／許容錯乱円キャプション。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/07_quick_review_dual_raw.png" width="280" alt="デュアル保存 DNG の Quick Review FIT カード。本物の RAW ヒストグラムとファイル情報を表示"><br><strong>07 · Quick Review · RAW カード</strong><br>DNG の IFD0 から表示する FIT プレビュー、真の RAW ヒストグラムと診断、ペア JPEG の情報。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/08_quick_review_100_zoom.png" width="280" alt="100% の Quick Review。レンズテストターゲットのシャープな領域クロップとパン位置の表示"><br><strong>08 · Quick Review · 100% 検査</strong><br>ペア JPEG を 1:1 で切り出した BitmapRegionDecoder の領域表示。ドラッグで領域が移動。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/09_settings_camera_themes.png" width="280" alt="Graphite テーマのカメラ設定ページ。6 つのパレット見本、スプラッシュ速度、グローバルなモーションスタイルと速度を表示"><br><strong>09 · カメラ設定、テーマ、モーション</strong><br>6 テーマの見本、独立したスプラッシュ速度、グローバルなリズムと速度のコントロール。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/10_settings_pro_controls.png" width="280" alt="Blueprint テーマの Pro 設定ページ。モニタリングと画幅、プレビュー Look カード、多彩なプロ向けコントロールを表示"><br><strong>10 · Blueprint の Pro コントロール</strong><br>Blueprint テーマの Pro ページ。フレームメタデータ、偽色、波形、プレビュー Look、その先に続くコントロール。</td>
<td width="50%" align="center" valign="top"><img src="docs/media/11_root_auth_dialog.png" width="280" alt="低温時の充電制限を有効にする Root 権限の確認を求める Material ダイアログ。正確な sysfs ノードと復旧動作を表示"><br><strong>11 · Root 同意ダイアログ</strong><br>実際の低温充電制限確認。理由、正確なノード、復旧、システム認可に関する注意。</td>
</tr>
<tr>
<td width="50%" align="center" valign="top"><img src="docs/media/12_output_mode_jpeg_only.png" width="280" alt="JPEG のみモードの Quick Review。独立したフル解像度 JPEG の情報カードと JPEG Only インジケーターを表示"><br><strong>12 · JPEG のみの Quick Review</strong><br>独立 JPEG の情報カード。RAW、SOF3、LSC は明示的になく、100% はこの JPEG をデコード。</td>
<td width="50%" align="center" valign="top"><br><br><strong>動画 · ワークフロー全体</strong><br><a href="https://github.com/L1daye/Thyme108-RAW/releases">GitHub Releases ページでデモを視聴する →</a><br><br>MP4 は Release 資産で、Git にはコミットされていません。最終修正版 R8 ビルドを scrcpy 5.2 で録画した 1080×2340、89.90 秒の映像で、自然な可変フレームレートです。要求上限は 60 fps ですが、平均はおよそ 48.5 fps であり、一定の 60 fps ではありません。</td>
</tr>
</table>

**スクリーンショットの出所 — 正確なビルド。** `00_splash_icon.png` は、最終修正版 R8 パッケージの動画（`2e059f…`、SHA-256 は後述）からデコードしたフレームで、リソース縮小の keep 修正後に復元されたアイコンを示します。**`01–12` は、その直前の R8 Release 候補 `26f437…` で撮影されました。** 通常のカメラ／設定／レビュー UI は同じですが、その候補ではスプラッシュアイコンのリソースが縮小によって誤って削除されていました。最終パッケージで 1 枚ずつ撮り直したわけではなく、代わりに最終パッケージで修正済みスプラッシュ、フック分離、SOF3、BIN 2×2、収録済みのデュアル保存／Quick Review 全体を独立に再検証しました。スクリーンショットは候補由来の通常 UI と正直に明記し、古い Debug の画像で代用することはしていません。任意の琥珀色ジャイロ警告画像は撮影しておらず、含まれていません。

## ビルドと署名

### 要件

- **JDK 17 以上**。v1.2.0-beta リリース準備ビルドは **Eclipse Temurin JDK 21.0.13** を使用しました。Java／Kotlin バイトコードのターゲットは Java 17 です。
- **Android SDK**：設定済みの **compileSdk 37.1**、`minSdk 29`、`targetSdk 33`。初回ビルドでは Gradle が AndroidX／Compose の依存関係をオンラインで解決します。
- **Android NDK r28 以上**を `ANDROID_NDK_HOME` にエクスポートしていること。検証したローカル NDK は **r28.0.13004108** です。`buildThymeSof3` タスクは NDK の `aarch64-linux-android29-clang` を `-O3 -pthread` と 16 KB ページサイズのアライメント付きで呼び出し、arm64-v8a ライブラリーを生成します。
- ツールチェーンのバージョンは固定されています。Gradle wrapper **9.6.0**、Android Gradle Plugin **9.5.3**（Kotlin 組み込み。古い `org.jetbrains.kotlin.android` プラグインは適用しないこと）、Kotlin Compose プラグイン **2.5.0**、Compose BOM **2026.12.00**。[`gradle/libs.versions.toml`](gradle/libs.versions.toml) と [`app/build.gradle.kts`](app/build.gradle.kts) を参照してください。
- 撮影経路を実際に動かすには、対応する **Xiaomi Mi 10S（`thyme`、S5KHMX）**が必要です。APK のビルド自体にスマートフォンは不要です。本物の 108MP RAW には、上記の対応する KernelSU と **Thyme108 B2 Proxy `v0.3-dma-sync-integrity`** モジュールも必要です。そのモジュールをフラッシュしていない場合、アプリはコンパイルと起動はできても、ここで説明する真の 108MP RAW DNG は得られません。

### ソースからビルド

Windows PowerShell で、このリポジトリのチェックアウトから始めます：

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

Debug ビルドが成功すると `BUILD SUCCESSFUL` と表示され、`app/build/outputs/apk/debug/app-debug.apk` が書き出されます。起動するとコールドスタートのスプラッシュに続いてファインダーが表示されます。純正のハードウェアでも UI は動作しますが、真の RAW 撮影には前述のデバイス側の前提がさらに必要です。POSIX wrapper も同等です（`./gradlew assembleDebug --stacktrace`）。`buildThymeSof3` は debug／release の JNI マージ前に自動で配線され、`.\gradlew.bat buildThymeSof3` としても呼び出せます。生成されるネイティブ出力は `app/build/generated/jniLibs/arm64-v8a/libthyme_sof3.so`、APK は `app/build/outputs/apk/` の下に置かれます。Gradle のキャッシュ、APK、`.so` ファイル、`local.properties` は無視され、コミットしてはなりません。

v1.2.0-beta リリース準備の公式署名ビルドでは次を実行しました：

```powershell
.\gradlew.bat clean assembleRelease --console=plain
```

終了コード 0 で完了し、R8、リソース縮小、`buildThymeSof3 -O3` が有効でした。公式署名 APK は Git 外に保存します。このプレリリースについてホスト型 CI の実行実績はありません。

### 公式ローカル署名（環境変数のみ）

完全な署名環境がない場合、`assembleRelease` は未署名のままです。公式ローカル署名は**一時的なプロセス環境変数だけ**から読み、リポジトリ内プロパティーは使いません。ハードコードされた keystore パス、エイリアス、パスワードはありません：

```powershell
# プレースホルダーのみ。正式 keystore はリポジトリ外に置いてください。
$env:THYME_KEYSTORE_PATH = "<path-to-external-release-jks>"
$env:THYME_KEYSTORE_PASS = "<store-password>"
$env:THYME_KEY_ALIAS = "<key-alias>"
$env:THYME_KEY_PASS = "<key-password>"

.\gradlew.bat clean assembleRelease --stacktrace
```

4 変数が揃うとメモリ内にだけ `officialRelease` 設定が作られ、優先使用されます。v1.2.0-beta の Gradle 設定は v2/v3 を有効化し、今回の実測成果物はメンテナー外部の 4096-bit RSA 証明書で署名後、`apksigner verify --verbose --print-certs` で確認しました。旧 `releaseTest` は QA 用の一時証明書経路としてのみ残り、本番署名ではありません。鍵、パスワード、`local.properties`、APK/AAB、コンパイル済み `.so` をコミットしないでください。

## 実測された Release エビデンス

### v1.3.0-beta 公式署名リリース準備パッケージ

現在の Pre-release は **`v1.3.0-beta` / versionCode 22**、application id `app.thyme108.compose` です。公式ローカル署名パッケージは Git の外に保管し、公開の可否は別途決定します。

| 項目 | 実測結果 |
|---|---|
| 公式ローカル署名 APK | **6,198,023 bytes**、SHA-256 `3670881fb9b2efb9e74c9650bf8cc98400dba1c9a9b198d64e788c4edbb8e644`。ソースから `clean assembleRelease`、R8・リソース縮小・`lintVitalRelease`・NDK `-O3` を含み、メンテナー外部の公式 keystore で署名。 |
| 署名前の未署名対照 | コミット **`0e12df2`** の公式署名前は **6,169,351 bytes**、`8f2e189` 基準 3,987,212 bytes から **+2,182,139 bytes（+54.7284%）**。署名ブロックで 28,672 bytes 増え、署名済みは基準から **+2,210,811 bytes（+55.4475%）**。いずれも 7 MiB 未満です。 |
| 署名検証 | `apksigner verify --verbose --print-certs`：**Verifies**、v3=true、v2=false、v1=false、v3.1=false、v4=false。`zipalign -c -P 16 -v 4` 成功。署名者 1、`CN=L1daye`、RSA **4096-bit**、証明書 SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7`（v1.2.0-beta と同一証明書）。 |
| Badging／マニフェスト | `aapt2 dump badging`：`app.thyme108.compose`、versionCode 22、versionName `1.3.0-beta`、minSdk 29／targetSdk 33、compileSdk 37、`debuggable` なし。`<queries><package android:name="app.spektralab" /></queries>` を保持。 |
| Release 分離 | 単一 `classes.dex`（**3,205,120 bytes**、16,477 strings）。デバッグマーカー **0 ヒット**、本番マーカー **45** 項目（新文案・SOF3 統計・ペアプレビュー文字列を含む）。`nativeDebugProp` はちょうど **1 箇所**。 |
| 同梱資産とネイティブライブラリー | 8 本の cube・manifest・license はソースとバイト一致、license SHA-256 `7a492239d6c6dd419f5ab730e43501bf7c2bcf6465003ca1f89ee62854f6b7e3`。`lib/arm64-v8a/libthyme_sof3.so` は **89,488 bytes**、SHA-256 `d49490fd534daaff511a3551f39cd88cb6b60c9059b65a317dc9cbae882db76c`（新 Simplex 核）。 |
| QuickReview ガードと Linear DNG 修正 | 既存 SpektraLab 三状態ガードは維持（`bin3+SOF3` 直接起動、CFA 警告/取消/確認、JPEG-only 灰色）。新規実機 BIN 3×3 + SOF3 は真の `SOF3 ON · 1.40× · 省 28.4%` / `1.40× storage` と可視ペア JPEG FIT フォールバック `previewStatus=paired_jpeg_fallback` を表示し、compression 7 / photometric 34892 の SOF3 生タイルに JPEG strip がない場合も黒画面「内嵌预览不可用 (comp=7)」になりません。 |
| 公式パッケージ冷起動スモーク | 最前面許可後に Debug をアンインストールし新公式 APK をインストール。端末から取得した base APK はアーカイブの SHA-256 `3670881fb9b2efb9e74c9650bf8cc98400dba1c9a9b198d64e788c4edbb8e644` と一致。最終 clean 冷起動は `LaunchState: COLD`、TotalTime **319 ms**、`CAMERA_OPENED dt_ms=25`、`CAMERA_PREVIEW_READY configureMs=193 totalOpenMs=221 recoveryAttempts=0`、ライブビューファインダー画像を保存。公式スモークの crash buffer は空/プロジェクトヒット 0、tombstone はそのスモーク前後で **64/64 ハッシュ一致**、SELinux `Enforcing`。以前の Debug 期間（再起動を含む）には無関係なシステム `aapt` が `tombstone_19` を更新し、無関係な `com.google.android.configupdater` FATAL が crash buffer に記録されましたが Thyme108 のクラッシュはありません。現在 UID **10494**、RAW 使用前に KernelSU Manager で公式パッケージへ `su` を再許可してください。 |

### 歴史的記録：v1.2.0-beta リリース準備用の公式署名パッケージ

以下は前世代の公式署名パッケージの実測記録であり、現在のパッケージではなく歴史的証拠として保持します。

| 項目 | 実測結果 |
|---|---|
| 公式ローカル署名 APK | **3,998,136 bytes**、SHA-256 `f3c0744968415f64cda2160709cd191dcf3ed51a8f7fa0fbf85d2a87f6e2fa7e`。ソースから `clean assembleRelease`、R8・リソース縮小・NDK `-O3` を含み、外部公式 keystore で署名。ファイルは Git 外に保持。 |
| 署名検証 | `apksigner verify --verbose --print-certs`：**Verifies**、v3=true、v2=false、v1=false、v3.1/v4=false。署名者 1、`CN=L1daye`、RSA 4096-bit、証明書 SHA-256 `021f5f7ec2d801cbb0b46fb175cbcf09b34fed6cd50a7e2dc3cfa537ad0cd9a7`。`zipalign -c -P 16 -v 4` 成功。 |
| Badging | `app.thyme108.compose`、versionCode 21、versionName `1.2.0-beta`、minSdk 29 / targetSdk 33、`debuggable` なし。 |
| Release 分離 | `classes.dex` 1 個。`V110DebugHarness`、各 suite 名、`debug.thyme`、MCP bridge/job、SOF3 デバッグ latch は Release DEX で 0 ヒット。既存の未参照 JNI 名 `nativeDebugProp` は keep 規則により 1 箇所のみ。 |
| v1.1 JPEG ベイク | 実機 108MP で Java ヒープ増分 **5.035–8.805 MB**、ネイティブ変換+JPEG エンコード約 **2.84–4.06 s**。ベイク後 DNG RAW16 payload は保持 RAW16 一時ファイルとバイト一致、IFD0 プレビューは未グレーディング。 |
| v1.2 mono108 | 実撮影 DNG 5 件。ネイティブ作業セット **18,701,888 bytes**、非圧縮合成 2.63 s、SOF3 合成+エンコード 4.04–5.88 s、ヒープ増分 3.49–10.09 MB、payload 削減 **33.19%–35.98%**。LibRaw は全件単チャンネル、darktable 5/5。 |
| 最終小修正と起動スモーク | mono108 システム Toast を `计算 RAW · 黑白 · 108MP` に短縮し、完全な声明はパネル/設定/snapshot に保持。一時 `PreviewHint` は四方向の最短回転に追従。許可を得て Debug をアンインストール後、公式署名 APK を Mi 10S にインストールし、Compose のライブビューファインダーまでコールド起動、`CAMERA_PREVIEW_READY`（recoveryAttempts=0）を記録し、直近の crash buffer に該当なしでした。最終パッケージで四方向を再撮影してはいません。 |

### 歴史的ベースライン：v1.0.0-beta（versionCode 18）

以下の Phase 5A 証拠は歴史的実測として保持し、v1.2 公式パッケージで全項目を再試験したとは主張しません。

Phase 5A の受け入れは **`v1.0.0-beta`／versionCode 18**、application id `app.thyme108.compose` で実施されました。主要な実測事実を、付随する限界とともに以下へ列挙します。これにより、この README の主張を監査できます。

| 項目 | 実測結果 |
|---|---|
| 最終 R8 Release 検証 APK | **3,847,944 バイト（3.85 MB）**、SHA-256 `2e059f644ef369767594d4668a546779ffa80e338af13152899ae8cee5bdee09`。APK 内の arm64 `libthyme_sof3.so` は 66,392 バイト。一時テスト署名の QA 成果物で、Git の外に保存されています。 |
| 同じラウンドの Debug APK | 68,624,058 バイト（68.6 MB）。R8 Release は **64,776,114 バイトを削減 — 94.39% 小型化**。Debug は Release の 17.83 倍です。 |
| Release 分離 | R8 とリソース縮小を有効化。DEBUG 専用のブリッジファイル／コマンド、オーバーレイ注入、偽の水準器、Root テストプロパティー、SOF3 障害ラッチ、MCP 起動はコンパイル時に除去されます。最終 Release の実行時プローブで、これらが反応しないことを確認しました。`keep.xml` が動的に読み込まれるスプラッシュ drawable を固定します。 |
| ネットワークポリシー | 平文通信は既定で無効。正確なループバック `127.0.0.1` と `localhost` だけを許可し、サブドメインは含めません。Debug の MCP ブリッジはループバック専用で、Release では起動を拒否します。 |
| 最終 R8 SOF3 撮影 | DNG **96,705,103 バイト**、ペイロード 96,689,487、**2.2459×／55.47% 削減**、スレッド 6、フォールバックなし。 |
| 最終 R8 LinearRaw 撮影 | BIN 2×2 **6016×4512 RGB16 Linear DNG、162,866,704 バイト**、ペイロード 162,865,152、`k=64`、1 フレーム、計算時間 ≈1.76 秒、アキュムレーター解放済み。ここで再撮影したのは BIN 2×2 のみで、STACK3／HDR は撮影していません。 |
| 最終 R8 デュアル保存 | 実際のペア撮影で **217,301,072 バイトの DNG** と **23,352,067 バイトの JPEG** を生成。Quick Review はサムネイルから開き、100%（1000×1241 px 領域）を読み込んでファインダーへ戻りました。その録画中の Fatal／ANR はゼロでした。 |
| 30 秒間の Release アイドル観測 | シングルコア正規化 CPU **84.3%**、1,488 フレーム中 **janky 82 フレーム（5.51%）**、p50／p90／p95／p99 は **11／15／16／19 ms**、平均配送 **49.60 FPS**、GC 完了行なし、バッテリー 40.0→40.0 °C。アーカイブ済み Debug v0.5.6 の同スクリプト基準値：CPU 98.47%、janky 11.37%、p95 20 ms、43.44 FPS、バッテリー 36.2 °C。異なるビルドの観測比較であり、**同一コミットによる管理された A/B ではありません**。Release 実行の開始時点のほうが高温でした。 |

デモ動画：[`Thyme108-RAW-v1.0.0-beta-demo.mp4`](https://github.com/L1daye/Thyme108-RAW/releases) は Git ではなく **GitHub Releases ページ**で配信されています。1080×2340 H.264、89.90 秒、4,364 フレーム、音声トラックなし、31.3 MB。scrcpy 5.2 に `--max-fps=60` を指定しましたが、記録された端末出力は自然に可変で平均 **≈48.5 fps** のため、このプロジェクトは一定の 60 fps とは呼びません。そう見せるためのフレーム補間や重複フレームは行っていません。署名済み APK と必須の KernelSU モジュールは別々の Release 資産で、Git の追跡ファイルではありません。

## 対象デバイスと Beta の制限

- **対応端末は 1 機種のみ。** Xiaomi Mi 10S（`thyme`、S5KHMX）だけを対象とします。センサーキャリブレーションテーブル、GRBG 位相、B2 リモザイクの受け渡し、RAW16 の寸法、root ノード名はハードウェア固有です。`minSdk 29` はビルドマニフェスト上の事実であって、他の Android 端末との互換性を約束するものではありません。検証端末は Android 13 を実行していました。
- **Beta 品質。** `v1.2.0-beta` はプレリリースです。安定版になる前に API、ファイル形式、設定が変わる可能性があり、公開安定版や移行保証はまだありません。
- **RAW 環境にはフラッシュ済みモジュールが必須。** 真の 108MP DNG には KernelSU、有効化された **Thyme108 B2 Proxy `v0.3-dma-sync-integrity`** モジュール、そしてインストール済みアプリの UID に対するスーパーユーザー要求の許可が必要です。新しい署名証明書で再インストールすると UID が変わるため、KernelSU Manager で再認可が必要になる場合があります。リポジトリには root インストーラーもモジュールバイナリーも含まれません。モジュールや許可がなければ通常の JPEG にフォールバックし、未改造またはモジュールのない端末での RAW 撮影として提示してはなりません。
- **Root トグルは任意かつ限定的。** Root を呼び出す機能スイッチは、露光中のバックライトオフと低温時の充電制限の 2 つだけです。どちらも既定はオフで確認が必要です。保護機構はこの後で説明します。この「2 つのみが任意」という記述は、上記の B2 前提を取り除くものではありません。
- **検証範囲は明示的です。** 最終 R8 パッケージでは、スプラッシュ全体、フック分離、SOF3、BIN 2×2、実際のデュアル保存／Quick Review、収録デモ全体を再検証しました。より広い操作マトリクス（3 モード、SOF3 と併用した LSC、テーマ／モーション、Root 認可、SAF 往復、フォーカスルーペ、偽色、測光オーバーレイ）は、主にスプラッシュリソースの keep 修正前の R8 候補から得たものです。そのためスクリーンショット `01–12` は候補由来と明記しています。最終パッケージが以前のすべてのサブテストを再実行したという主張はしていません。
- **Release では未計測の項目。** STACK の 3／5 フレームと 3 露光 HDR は、固定三脚を確認できなかったため Release 検証で再撮影していません。BIN 2×2 は計測済みですが、3×3、フォーカスブラケット、すべてのカスタム LUT 分岐、あらゆる旧プリセット／悪意ある入力は、最終パッケージで個別に再認証されていません。任意の琥珀色ジャイロ警告の画像は撮影していません。
- **RAW 計算は画質の保証ではありません。** Linear DNG モードは、異なる RGB16 出力のために空間解像度や取得時間を引き換えにします。これらはツールであり、一つのアルゴリズムがすべてのシーンに適するという主張ではありません。性能値は 1 台の暖まった端末／1 回の計測窓から得たもので、バッテリーや熱に関する普遍的な保証ではありません。
- **Release バイナリーは Git の外に置きます。** アーカイブ済みの Phase 5A QA APK は使い捨てのローカル証明書で署名されていました。公式リリース署名済みの APK は、メンテナーの外部鍵で別途ビルド／配布され、公開前に検証されます。署名済み APK、フラッシュ可能なモジュール ZIP、31 MB の MP4 は追跡されず、GitHub Release 資産に属します。チェックサムは `SHA256SUMS.txt` にあります。
- **mono108 証拠の境界。** Neutral、Red、Green はそれぞれ実機撮影しましたが、Yellow、Orange は同じ重み付き合成経路に実装済みでも**個別撮影していません**。赤/緑の ROI 数値は別々の順次フレームを同じフレームの壁 ROI で正規化した相対傾向で、認定グレーカードによる絶対色度測定ではありません。SOF3 と非圧縮 neutral チャートも別撮影であり、同一フレームの bit-exact コーデック比較ではありません。
- **mono108 はハードウェア・モノクロセンサーではありません。** Bayer CFA から線形領域で単チャンネル合成した派生 Linear DNG です。通常の CFA DNG 経路は不変で、27MP/12MP の BIN、STACK、HDR は引き続きカラー 3 チャンネル RGB16 LinearRaw です。
- **フィルター検証範囲とプレリリース。** v1.1 JPEG ベイクは実機 108MP のウォーム、カスタム、白黒、故障フォールバックを測定しましたが、最終 v1.2 パッケージですべての LUT/旧プリセットを個別認定したものではありません。任意 `rawMonoFilter` 追加後の C1–C3 入出力対話は個別再試験していません。公式署名パッケージはインストールと起動・カメラプレビューのスモークに合格しましたが、より広い実機体験と push/tag/公開の判断はメンテナーに残ります。

## セキュリティとプライバシー

- **ローカルファーストのカメラ。** 撮影データは処理と Quick Review のため、端末の MediaStore／プライベート作業ストレージへ書き込まれます。プロジェクトには分析 SDK、広告 SDK、クラウドアカウント、アップロードサービスはありません。任意の個人 EXIF（撮影者、著作権、GPS）は既定でオフで、明示的に有効化して入力した場合にのみ追加されます。
- **平文通信を一律に許可しない。** [`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml) は `cleartextTrafficPermitted=false` をグローバルに設定し、正確な `127.0.0.1`／`localhost` だけに平文を許可します（`includeSubdomains=false`）。HTTP-JSON ブリッジは DEBUG 診断用の一つだけで、厳密に `127.0.0.1` へバインドされます。その起動処理は Release からコンパイル時に除去され、`start()` も非 DEBUG ビルドを独立に拒否します。
- **Git に秘密情報も専有バイナリーも置かない。** 署名鍵、keystore、APK、コンパイル済み `.so`、撮影データ、MP4 はバージョン管理の外にあります。アプリのネイティブライブラリーは管理下の C ソースからビルドされます。`ThymeB2Bridge` は既知のハッシュ確認後に `su` 経由で端末へインストール済みのベンダー環境と通信するだけで、ベンダーファイルを変更しません。必須の B2 プロキシモジュールは別途ホストされる Release 資産で、アプリの Git ソースの一部ではありません。
- **Root 実験機能 1 — 露光中のバックライトオフ。** 既定は OFF。ユーザーが確認し Root プローブが成功すると、アプリは元の明るさを保存し、センサーの暗電流／漏れ光と発熱を抑えるため、撮影／露光ウィンドウの間だけ `/sys/class/backlight/panel0-backlight/brightness` に `0` を書き込みます。タッチ、2 回目のシャッター／キャンセル、撮影またはシーケンス完了、バックグラウンド移行、終了、無効化、または上限付きウォッチドッグで元の値を復元します。読み取り／書き込み／読み戻しの失敗はロールバックされ、スイッチは OFF のままです。Phase 5A の実際の Root ウィンドウでは明るさ `0` を読み戻し、撮影後に元の `596 / 2047` へ復元されました。
- **Root 実験機能 2 — 低温時の充電制限。** 既定は OFF。明示的な確認後、アプリは `/sys/class/qcom-battery/restrict_chg` の以前の状態（基準値 `0`）を保存し、`su -c id` を確認して `1` を書き込み、読み戻します。有効かつフォアグラウンドにある間だけ維持され、無効化、バックグラウンド移行、画面オフ、終了、またはウォッチドッグで元の値を復元します。失敗、タイムアウト、または別のプログラムが既にノードを変更した証拠がある場合は、理由を示してトグルを OFF のままにします。これは充電電流を制限するもので、0 mA のバイパスではありません。ダイアログと復旧に関する文言はスクリーンショット `11` にあります。
- **アプリによるベンダー／allowlist の改変はなし。** プロジェクトの Android コードは、ベンダーライブラリーや KernelSU allowlist のエントリーを書き込みません。2 つの実験スイッチのための Root は同意後にのみ確認されます。フル RAW 撮影はさらに、別途インストールされた B2 モジュールと、アプリ固有のスーパーユーザー許可に依存します。

## コントリビューション

[対象リポジトリ](https://github.com/L1daye/Thyme108-RAW)では Issue と焦点を絞った Pull Request を歓迎します。この Beta は特定のセンサーとベンダー環境に密接に結びついているため、有用な不具合報告には、端末モデル、ビルドフィンガープリント／Android バージョン、アプリの versionName と versionCode、出力が DNG／デュアル／JPEG のどれだったか、正確な再現手順、期待結果と実際の結果、関連する logcat の行を含めてください。ログや画像を投稿する前に、個人的なパス、シリアル番号、撮影メタデータ、その他の私的情報を除いてください。

変更はデバイスに対して正直でレビュー可能に保ってください。変更が明示的に正当化され、テストされている場合を除き、`app.camprobe` の JNI 互換名、CameraBridge／CameraState のスナップショット契約、GRBG の扱い、色キャリブレーション、既存の失敗時ロールバックを維持します。APK、コンパイル済みネイティブバイナリー、keystore ファイル、専有ベンダーライブラリー、大きな動画、無関係な個人的撮影データを添付しないでください。実行できる Gradle ビルドを実行し（最低でも Debug、縮小設定や JNI を変更するなら Release）、実機でテストした内容とコンパイルだけを確認した内容を説明してください。セキュリティ上敏感な発見では、悪用可能な詳細や端末の私的情報を最初から公開 Issue に出さず、対象リポジトリで GitHub が private reporting channel を提供している場合はそれを利用してください。

## ライセンスと帰属表示

- **プロジェクトのライセンス：** [GNU General Public License v3.0](LICENSE)（GPL-3.0）。ライセンス全文は [`LICENSE`](LICENSE) にあります。ソースと再配布はその条件に従う必要があり、この Beta には保証がありません。
- **著作権とアートワーク：** Copyright (C) 2026 **L1daye (@L1daye)**。ランチャーのフォアグラウンド、アダプティブアイコンの各解像度、`ic_thyme_splash.png`、公式 RGBA カバー原画、そこから派生したバナーは、[`NOTICE`](NOTICE) に記録された帰属のもと、このリポジトリとともに公開されるプロジェクトのアートワークです。コールドスタートアイコンは `app/src/main/res/raw/keep.xml` で固定され、RGBA カバー原画は [`docs/media/camera_raw_s2_final_transparent.png`](docs/media/camera_raw_s2_final_transparent.png) で参照できます。
- **サードパーティソフトウェア：** Jetpack Compose、Material 3／AndroidX、Kotlin、Gradle は、Apache License 2.0 のもと [`NOTICE`](NOTICE) に帰属が記載されています。これらは独自のライセンスのままであり、プロジェクトの GPL 表示がそれらを置き換えることはありません。この Git リポジトリにはサードパーティソースも Xiaomi の専有リモザイクライブラリーも同梱されていません。別途ホストされる KernelSU モジュールには RAW 撮影に必要なデバイス固有の実行時コンポーネントが含まれ、アプリのソースの一部ではありません。
- **spektrafilm スペクトル LUT パック（CC BY-SA 4.0）：** `app/src/main/assets/luts/builtin_*.cube` の 8 本は **Andrea Volpato** の spektrafilm プロファイル／LUT 出力の直接派生作品で、出典 [github.com/andreavolpato/spektrafilm](https://github.com/andreavolpato/spektrafilm)、commit `3bb2c2d2801ff68b92019cf1dbcbb133d60832bc`、ライセンス **Creative Commons Attribution-ShareAlike 4.0 International** です。上流ライセンス原文は [`LICENSE-SPEKTRAFILM.txt`](LICENSE-SPEKTRAFILM.txt)、帰属・焼成パラメーター・変更は [`NOTICE`](NOTICE)、アセットマニフェスト、設定第 3 ページに記載しています。本パックは CC BY-SA 4.0 のままで、プロジェクトのオリジナルコード／アートは GPL-3.0 です。
- **リリース履歴：** `v1.0.0-beta` のコミットまで追跡可能な変更、計測したパッケージング／性能結果、プレリリースの注意事項は [`RELEASE_NOTES.md`](RELEASE_NOTES.md) を参照してください。[GitHub Releases ページ](https://github.com/L1daye/Thyme108-RAW/releases) では、ソーススナップショット、別途ホストされるデモ動画、署名済み APK、必須の **Thyme108 B2 Proxy v0.3** KernelSU モジュール資産を確認できます。
