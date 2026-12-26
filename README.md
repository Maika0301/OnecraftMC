# OnecraftMC

Paper 26.3 上で動く、町づくり・建国・同盟・攻城戦のサバイバルサーバー。Java 版と統合版は同じワールドに参加します。GitHub はソースの保管場所です。サーバーは起動した Linux マシンで稼働します。

## 起動

64 ビットの Ubuntu / Debian / Raspberry Pi OS、Bash、更新済みの Python 3.9 以上、CA 証明書、インターネット接続を想定しています。Windows では WSL2 の Linux フォルダーに展開してください。専用の空フォルダーで一般ユーザーとして実行します。

```bash
git clone https://github.com/Maika0301/OnecraftMC.git
cd OnecraftMC
./start.sh
```

GitHub から ZIP で取得した場合は、展開したフォルダーで `bash start.sh` を実行します。2 回目以降の起動は同じフォルダーで `./start.sh` または `bash start.sh` だけです。

1. 初回だけ [Minecraft EULA](https://aka.ms/MinecraftEULA) を読み、同意する場合のみ `yes` と入力します。
2. JDK 25 がなければ x86_64 / ARM64 Linux 用 Temurin JDK 25 をプロジェクト内に導入します。配布物を SHA-256 または SHA-512 と照合し、OnecraftWorld を自動ビルドします。
3. ワールド生成と SiegeWar の権限設定のため、一度サーバーが停止します。自動的に再起動するので、再起動後の `Done` まで待ちます。最初は参加許可リストが有効です。
4. サーバーのコンソールに次のコマンドを入力します。名前は自分や参加者のものに置き換えます。

| 用途 | コンソール入力 |
| --- | --- |
| Java 版を許可 | `whitelist add JavaName` |
| 統合版を許可 | `fwhitelist add XboxName` |
| 読み込んだプラグインを確認 | `plugins` |
| 保存して終了 | `stop` |

統合版の登録には Floodgate の接頭辞を付けません。名前を解決できない場合は一度接続を試してから再登録し、[Geyser の FAQ](https://geysermc.org/wiki/geyser/faq/) を確認してください。

## 接続

| クライアント | ポート | 接続の仕組み |
| --- | --- | --- |
| Java 版 1.7.2〜26.4.1 を想定 | TCP 25565 | ViaVersion 5.13.2、ViaBackwards 5.13.2、ViaRewind 4.2.1 |
| 統合版の Geyser 対応バージョン | TCP と UDP の両方 19132 | Geyser-Spigot、Floodgate、NetherNet |

同じ LAN 内ではホストの LAN 内 IP を指定します。外部からの参加には別途ネットワーク設定が必要です。ルーターやファイアウォールの設定は変更しません。Java 版のアカウント認証は有効、署名済みプロフィールの強制は旧版対応のため無効です。

1.7.2 は古いため実験的な扱いです。認証、表示、ブロック置換、チャットや戦闘に差が生じる場合があります。戦争に参加する場合は、旗が使える新しいクライアントを推奨します。サーバー側の戦闘仕様は 26.3 です。統合版は初回に取得する [Geyser の対応表](https://geysermc.org/download/) が基準です。将来の 26.x や Snapshot の互換性は保証されません。

## 最初の国を作る

Towny 0.103.3.0 と SiegeWar 3.7.0 を使用します。EssentialsX 2.22.1 と VaultUnlocked 2.21.1 でゲーム内の資金を管理します。新規プレイヤーの所持金は 5,000、町と国の基本維持費は 0 です。スポーン保護と既存の町から離れ、未領有地で始めてください。

| 順番 | ゲーム内コマンド | 内容 |
| --- | --- | --- |
| 1 | `/town new Kuro` | 250 で町を作成 |
| 2 | `/town deposit 2000` | 自分の所持金から町に入金 |
| 3 | `/nation new Neko` | 町の銀行から 1,000 を使って建国 |
| 4 | `/nation deposit 1000` | 国庫に軍資金を入金 |
| 5 | `/town claim` | 隣接する領地を拡大 |
| 6 | `/town invite PlayerName` | 住民を招待 |
| 7 | `/nation rank add PlayerName private` | 自国の住民を兵士に任命 |
| 8 | `/nation ally add OtherNation` | 同盟を申請 |

確認を求められた場合は表示されたコマンドで承認します。町名・国名は例です。初期設定では 1 人から建国できます。

## 攻城戦

- 新設された町は 24 時間保護されます。開戦可能日は毎日、戦闘枠は日本時間の 19 時と 21 時から各 45 分、1 回の包囲につき最大 3 枠です。サーバーは戦闘時間中も起動しておきます。
- 国王か将軍が対象の町の境界近くの未領有地に白以外の旗を設置します。国庫に相手の領地 1 区画あたり 20 の資金が必要です。保護期間や平和設定などによって開戦できない場合があります。
- 軍の階級を持つプレイヤーが旗を確保して戦います。`/sw hud 町名` で状況を確認できます。勝利後も首都は占領できない設定です。
- 詳細は [SiegeWar の遊び方](https://github.com/TownyAdvanced/SiegeWar/wiki/Siege-War-User-Guide) を参照してください。曜日、保護期間、戦闘時間はこのサーバー独自の設定です。

## 国旗・武器・世界地図・新聞

[OnecraftWorld](plugin/) が Towny・SiegeWar・[squaremap](https://modrinth.com/plugin/squaremap/version/6wmZVQBO) と連携します。既存の環境ではコンソールで `stop` を実行し、サーバーフォルダーをバックアップしてからリポジトリのルートで次の操作を行います。

```bash
git pull --ff-only
./start.sh
```

最初のビルド時には Paper のライブラリを展開します。ソースや依存先が変わると次回起動時に再ビルドします。`plugins` で OnecraftWorld・squaremap・Towny・SiegeWar が有効か確認してください。

### 国旗

1. 国王は `/ocflag set blue circle:white border:yellow` で、青地に白い円と黄色の縁を登録できます。登録時にアイテムは不要です。
2. 国民は `/ocflag` でデザインを確認し、地色と同じ無地の旗を未加工の状態で 1 本だけメインの手に持ちます。
3. `/ocflag copy` でその旗に模様が付きます。すでに作成した旗は国旗の再登録後も元の模様を保ちます。

地色に続けて `模様:色` を最大 6 層まで指定できます。模様は `circle`、`diamond`、`cross`、`x`、`border`、`top`、`middle`、`bottom`、`left`、`right`。色は Minecraft の染料の英語名です。例は `red`、`lime`、`light_blue` です。SiegeWar の開戦用には白以外の地色を選んでください。

### 武器

`/ocweapons` で作業台のレシピを確認できます。四隅は空けてください。

| 武器 | 中央 | 上 | 左右に各 1 個 | 下 | 効果 |
| --- | --- | --- | --- | --- | --- |
| 疾風の剣 | 鉄の剣 | アメジストの欠片 | 金インゴット | エンダーパール | ダメージ増加 II。直接攻撃でダメージを与えると 2 秒間加速 |
| 星灯りの弓 | 弓 | アメジストの欠片 | グロウストーンダスト | 金インゴット | 射撃ダメージ増加 II。通常の矢に発光効果を付与 |

専用能力はプラグインが作成したアイテムに付与されます。金床で名前だけ変えたアイテムには付きません。

### 世界地図と勝敗

- `/ocatlas` で案内を表示します。初期状態ではサーバー本体のブラウザーから [世界地図](http://127.0.0.1:8080/) にアクセスできます。Minecraft のワールドの地形を描く地図です。未描画の場所は探索後の更新を待ちます。
- **領土・占領地** は町が実際に所有する区画を表示します。国旗の最初の模様の色を国の色に使います。無地の場合は地色です。国旗がない場合は Towny の色または国・町ごとに割り当てた色を使います。
- **攻城戦・直近の勝者** では包囲中の町を橙色で表示します。決着時にその町の区画を勝者の色で塗り、勝者名を表示します。引き分けでは戦果の色を消します。勝者の色は決着時の記録です。
- 戦果レイヤーを非表示にすると現在の領土を確認できます。攻城戦に勝利してから SiegeWar の占領が成立すると、領土レイヤーも更新されます。首都の占領制限などは維持されます。地図データは決着時と通常約 30 秒ごとに再確認します。ブラウザーに反映されるまでさらに時間がかかる場合があります。
- 位置追跡は初期状態で無効です。地図は Minecraft の参加許可リストとは別の Web サービスです。LAN で共有する場合は、停止中に `server/plugins/squaremap/config.yml` の `settings.internal-webserver.bind` をサーバーの LAN 内 IP に変更し、`settings.web-address` と `server/plugins/OnecraftWorld/config.yml` の `map-url` に同じ閲覧 URL を設定します。後者のファイルがなければ作成します。地図には町の位置が出るので、アクセスできる範囲に注意してください。
- **ワールド境界** は起動時とワールド読み込み時に全ワールドで中心を X=0、Z=0 に設定し、Paper が許す最大幅まで広げます。既存の小さい境界も広がります。ゲーム本体の座標限界は残ります。

### 世界新聞

- `/ocnews` で最新順の新聞を本で開きます。古いクライアントなどで本が開かない場合は、`/ocnews 1` で最新記事をチャットに表示できます。2 以降は過去の記事です。
- 建国と攻城戦の決着を自動掲載します。OP または `onecraft.editor` を持つ編集者は `/ocnews post 本日、中央駅が開通しました` の形式で 72 文字まで投稿できます。記事は全員に告知されます。
- 最新 50 件の記事、国旗、町ごとの直近の戦果は `server/plugins/OnecraftWorld/config.yml` に保存されます。

## 管理とトラブル対応

- Java 版と統合版を合わせた参加上限は **11,000 人**（`max-players=11000`）です。既存サーバーは `stop` で停止し、`git pull --ff-only` の後で `./start.sh` を実行してください。更新後の初回だけ上限を 11,000 人に変更し、以降は手動設定を保持します。11,000 人での負荷試験は実施していません。
- ヒープ上限は 2 GB です。変更例は `RAM=4G bash start.sh` です。メモリ 4 GB のラズパイでは初期値から始めてください。
- 停止後に `server/` 全体を安全な場所にバックアップします。ワールド、銀行、権限、認証鍵を含むので公開しないでください。初回設定後は `server/server.properties`、`server/plugins/Towny/settings/config.yml`、`server/plugins/SiegeWar/config.yml` などの変更が保持されます。
- 初回は `swa install` と `townyworld world toggle warallowed on` を実行し、再起動で反映します。失敗した場合は `server/logs/latest.log` を確認します。起動中の二重実行や無関係な既存フォルダーへの導入は中止されます。
- `bash start.sh --prepare` は配布物の取得・検証のみ行います。取得先の障害、GitHub API 上限、配布形式変更では停止します。取得済みのバージョンとハッシュ値 は `server/downloads.lock.json` に固定されます。検証に失敗したファイルは退避してから再試行します。
- 統合版更新後に接続できない場合は、停止・バックアップ後に Geyser と ViaVersion の互換性を調べてください。Geyser と Floodgate だけを再取得するには、対応する 2 個の JAR を退避し、ロックファイル内の同名の 2 項目だけを削除してから起動します。
- `python3 -B -m unittest -v` でオフラインテストを実行できます。実際のプレイヤー接続、プラグイン間の互換性、ワールド生成は模擬テストの対象外です。

## 関連リンク

[Paper](https://papermc.io/downloads/paper) · [ViaVersion](https://github.com/ViaVersion/ViaVersion) · [Geyser](https://geysermc.org/wiki/geyser/setup/) · [Towny](https://github.com/TownyAdvanced/Towny) · [SiegeWar](https://github.com/TownyAdvanced/SiegeWar/wiki/Siege-War-Installation)
