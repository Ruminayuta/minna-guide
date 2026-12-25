# データベース設計

![主要テーブルの関係](images/database.svg)

## テーブル一覧

[テーブル定義](../src/main/resources/schema.sql) にある全31テーブルを掲載しています。外部キーの矢印は参照する列から参照先のテーブルを示します。

### 会員とガイド

| テーブル | 主キー | 外部キーと参照先 |
| --- | --- | --- |
| `members` | username | — |
| `profiles` | username | username → members |
| `guides` | id | author → members |
| `drafts` | username, draft_key | username → members |
| `editions` | guide_id, revision | guide_id → guides |
| `changes` | guide_id, revision | guide_id,revision → editions |
| `steps` | guide_id, revision, position_no | guide_id → guides |

### 閲覧範囲

| テーブル | 主キー | 外部キーと参照先 |
| --- | --- | --- |
| `invitations` | guide_id, username | guide_id → guides<br>username → members |
| `edition_members` | guide_id, revision, username | username → members<br>guide_id,revision → editions |
| `share_links` | guide_id | guide_id → guides |
| `link_readers` | guide_id, username | guide_id → guides<br>username → members |

### 質問・回答・補足

| テーブル | 主キー | 外部キーと参照先 |
| --- | --- | --- |
| `questions` | id | author → members<br>guide_id,revision,position_no → steps |
| `question_links` | copy_id | copy_id → questions<br>source_id → questions<br>original_id → questions |
| `messages` | id | question_id → questions<br>author → members |
| `message_links` | copy_id | copy_id → messages<br>original_id → messages |
| `notes` | message_id | message_id → messages |
| `direct_answers` | answer_id | answer_id → messages<br>parent_id → messages |
| `forks` | parent_id | parent_id → messages<br>question_id → questions<br>source_question → questions |
| `reactions` | target, username | username → members |

### 進捗・交流・通知

| テーブル | 主キー | 外部キーと参照先 |
| --- | --- | --- |
| `progress` | guide_id, revision, position_no, username | username → members<br>guide_id,revision,position_no → steps |
| `follows` | follower, followed | follower → members<br>followed → members |
| `favorites` | username, guide_id | username → members<br>guide_id → guides |
| `notices` | id | recipient → members<br>guide_id → guides |
| `reminders` | username | username → members |
| `push_devices` | username | username → members |

### 非表示と運営

| テーブル | 主キー | 外部キーと参照先 |
| --- | --- | --- |
| `blocks` | username, blocked | username → members<br>blocked → members |
| `hidden_messages` | username, message_id | username → members<br>message_id → messages |
| `flags` | target, actor, action | actor → members |
| `moderation_log` | 設定なし | — |
| `suspended` | username | username → members |
| `suppressed` | target | — |

## ビューと論理的な対応

- `posts` は質問と回答・返信をまとめ、投稿数の確認などに使います。
- `muted` は読者が非表示にした投稿と、新しい版へ移したコピーをまとめます。
- `steps` は `guide_id` と `revision` で版に対応します。版への複合外部キーは設定していません。
- `reactions.target` にはガイド・質問・回答や返信のIDが入ります。対象が複数のテーブルにまたがるため、外部キーの欄は会員への参照だけです。
