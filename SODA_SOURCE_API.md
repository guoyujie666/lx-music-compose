# 汽水音乐（SD）自定义音源 / Soda Music custom source
本应用仅提供 `sd` 来源识别、界面及自定义音源适配，不内置平台接口或播放地址。请在设置的自定义音源中导入并启用**有权使用**的脚本。普通仅声明 `musicUrl` 的旧脚本仍可用于已知曲目；如果脚本不提供搜索或浏览能力，对应页面会提示导入支持该功能的脚本。未声明搜索能力的 SD 不参加聚合搜索或自动跨源搜索。

The app provides source registration, UI and a custom-source adapter, not a bundled service endpoint or media source. Import and enable a script that is authorized to use its provider. URL-only legacy scripts can still resolve known tracks; discovery requires the optional metadata actions below.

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
