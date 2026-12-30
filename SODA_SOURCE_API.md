# 汽水音乐（SD）自定义音源 / Soda Music custom source
本应用内置 `sd` 的搜索、歌单、排行榜、歌词、封面及评论目录接口。播放地址仍由设置中启用的自定义音源脚本提供。只声明 `musicUrl` 的脚本即可配合内置目录使用；脚本若声明下方的元数据动作，对应功能优先使用脚本结果。

The app includes built-in Soda discovery, playlists, charts, lyrics, artwork and comments. Playback URL resolution still requires an enabled custom source. When that source declares one of the optional metadata actions below, the adapter uses its response for that action.

## Optional metadata actions

A script may declare a subset of the following actions under `sources.sd` in its existing `lx.send('inited', ...)` declaration. The `type` is `music`; supported playback quality names are `128k`, `320k` and `flac`. Metadata-only scripts may declare an empty quality list.

Use the normal `lx.on('request', handler)` contract. Every metadata response is a plain JSON object, not an array or a URL. IDs **must be strings**, including long numeric-looking IDs (JavaScript numbers cannot represent all 19-digit identifiers losslessly). The following tables describe the neutral app DTO, not a platform service contract.

| Action | Request info | Response data |
| --- | --- | --- |
| searchMusic | keyword, page, limit | list (tracks), total, page |
| tipSearch, hotSearch | keyword (tips only) | list (strings) |
| searchSongList | keyword, page, limit | list (playlists), page |
| getSongListTags | empty | list ({id, name, children?}) |
| getSongList | sortId, tagId, page, limit | list (playlists), page |
| getSongListDetail | listId, page, limit | list (tracks), total, page, info |
| getLeaderboards | empty | list ({id, name, pic?}) |
| getLeaderboardDetail | boardId, page, limit | list (tracks), total, page |
| getHotComments, getNewComments | songId, page, limit | list (comments), total, page, hasMore |

Track DTO: `{songId, name, singer, interval?, albumName?, albumId?, picUrl?, qualitys?: [{type, size?}], extra?: {string: string}}`. The metadata fields may alternatively appear under `meta` in the existing MusicInfo shape. Example **synthetic** response: `{"list":[{"songId":"9223372036854775801","name":"Test track","singer":"Test artist"}],"total":1,"page":1}`.

Playlist DTO: `{id, name, pic?, playCount?, author?, desc?}`. The optional playlist detail `info` uses the same fields without `id`. Comments use `{id,userName,avatar?,content,time,likes,userId?,location?,replies?,replyCount?,timestamp?}`. No provider-specific request code is included.

The existing `musicUrl`, `lyric` and `pic` contracts remain available when explicitly declared by a selected SD script. Pagination starts at 1; keep result pages within the requested limit, use empty lists for genuine end-of-results, and return the requested page number. The bridge bounds metadata responses and ignores late, cancelled or stale-script responses.

## SD / QS wire aliases

The app keeps a single visible/stored platform `sd`. A user-provided, authorized script can declare either `sources.sd` or `sources.qs` with the same action and quality whitelist. The host uses a single namespace for discovery (prefer a declaration with `searchMusic`, then another metadata action, then an available playback declaration; prefer `sd` on ties). It never combines the two declarations or retries another alias on an error.

Metadata returned by a script is bound to that script ID and its actual wire alias. Supply a string `songId` and, if needed by the script, the exact string top-level `id`; for `qs` without a supplied `id`, the raw `songId` is passed as the wire music ID, not a fabricated prefix. Reserved origin fields in `extra` are assigned by the host, not accepted from metadata responses. Internal QS track/cache IDs and catalog references are opaque; the actual ID remains unchanged on the wire. V34 legacy SD tracks and raw catalog IDs are routed only to an explicit `sd` declaration. Raw QS imports without valid origin metadata are not guessed or converted. A script claiming only URL resolution still does not provide discovery.

Update both phone and watch for provenance-bound Soda proxy playback. The watch checks the phone's declared alias-routing capability before forwarding an origin-bound track; older peers cannot safely resolve a scoped alias ID. Playlist/backup/sync metadata retains original IDs and scope, and no media content is included by the adapter.
