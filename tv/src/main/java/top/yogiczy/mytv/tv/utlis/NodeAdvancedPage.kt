package top.yogiczy.mytv.tv.utlis

/**
 * 手机/电脑上打开的「进阶设置」页面。
 *
 * 电视上用遥控器填不了字符串（代理地址、正则规则都得敲字），而内置的远程配置面板
 * （`/advance`，编译过的 SPA）没这两项。与其去改人家的压缩产物，不如自己吐一张小表单：
 * 读 `/api/configs` 拿现值，改完 POST 回同一个接口，走的还是既有的配置通道。
 *
 * 页面里不用 `$`（Kotlin 原始字符串的模板符号），JS 一律拼字符串。
 */
object NodeAdvancedPage {

    /**
     * 令牌注入版页面。
     *
     * 页面内所有 fetch 自动带 `X-Auth-Token`；打开后立刻把地址栏里的 `?t=` 擦掉，
     * 避免令牌被存进浏览器历史或被「分享链接」带走。
     */
    fun html(token: String): String = TEMPLATE.replace("__MYTV_TOKEN__", token)

    private val TEMPLATE: String = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>电视直播 · 进阶设置</title>
<style>
:root{color-scheme:light dark}
*{box-sizing:border-box}
html,body{max-width:100%;overflow-x:hidden}
body{margin:0;padding:16px;font:15px/1.6 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"Helvetica Neue",Arial,"PingFang SC","Microsoft YaHei",sans-serif;background:#f6f7f9;color:#1b1d21;overflow-wrap:anywhere;word-break:break-word}
@media (prefers-color-scheme:dark){body{background:#15171a;color:#e8eaed}}
h1{font-size:17px;margin:0 0 4px}
p.hint{font-size:13px;opacity:.72;margin:0 0 16px}
.card{background:#fff;border-radius:12px;padding:14px;margin-bottom:14px;box-shadow:0 1px 3px rgba(0,0,0,.07)}
@media (prefers-color-scheme:dark){.card{background:#1e2126;box-shadow:none}}
label{display:block;font-weight:600;margin-bottom:6px}
small{display:block;font-size:12px;opacity:.7;margin-top:6px;line-height:1.5}
input,textarea,select{width:100%;box-sizing:border-box;padding:10px;border:1px solid #c9cdd4;border-radius:8px;background:transparent;color:inherit;font:inherit}
@media (prefers-color-scheme:dark){input,textarea,select{border-color:#3a3f47}}
textarea{min-height:104px;font-family:ui-monospace,Menlo,Consolas,monospace;font-size:13px}
button{width:100%;padding:13px;border:0;border-radius:10px;background:#00897b;color:#fff;font-size:16px;font-weight:600}
button:disabled{opacity:.55}
#msg{margin-top:12px;font-size:14px;min-height:20px}
</style>
</head>
<body>
<script>
window.MYTV_TOKEN = "__MYTV_TOKEN__";
(function () {
  var tk = window.MYTV_TOKEN;
  var raw = window.fetch;
  if (tk && raw) {
    window.fetch = function (input, init) {
      init = init || {};
      var h = init.headers;
      if (h && typeof h.set === 'function') h.set('X-Auth-Token', tk);
      else if (h) h['X-Auth-Token'] = tk;
      else init.headers = { 'X-Auth-Token': tk };
      return raw(input, init);
    };
  }
  if (location.search) {
    try { history.replaceState(null, '', location.pathname); } catch (e) { }
  }
})();
</script>
<h1>进阶设置</h1>
<p class="hint"><a href="/">← 返回管理台</a>　改动会写进电视上的配置，刷新频道后生效。</p>

<div class="card">
  <label>聚合引擎（服务端源码）</label>
  <div id="enginestatus">读取中…</div>
  <div id="enginecompat" style="margin-top:6px;font-size:13px"></div>
  <small>APK 只带运行时和依赖，不含任何服务端源码。导入你自己准备的源码 zip 后才会启动聚合服务：
  zip 根目录（或唯一一层子目录）里要有 app.js 与 package.json，依赖由 App 提供，不需要打包 node_modules。
  也可以填仓库地址（owner/repo），App 会自动下载默认分支的源码包。</small>
  <input id="engineurl" placeholder="源码 zip 地址，或仓库 owner/repo" style="margin-top:10px"/>
  <button id="engineurlimp" style="margin-top:8px">从地址导入</button>
  <input id="enginefile" type="file" accept=".zip" style="margin-top:10px"/>
  <button id="enginefileimp" style="margin-top:8px">上传 zip 导入</button>
  <button id="engineremove" style="margin-top:8px;background:#c62828">移除已导入的引擎</button>
</div>

<div class="card">
  <label for="proxy">出站代理</label>
  <input id="proxy" placeholder="留空并保存 = 不使用代理"/>
  <small>供内嵌聚合服务抓海外源、YouTube 与「经代理转发」的自定义源使用。支持
  http://host:port、socks5h://user:pass@host:1080。填 socks5h 时域名交给代理解析，
  可绕开本地 DNS 污染。清空后再保存会删掉服务端已设的代理；从没在这里设过时，
  服务端自己配的代理保持不动。改完需重启聚合服务才生效。</small>
</div>

<div class="card">
  <label for="rules">流类型规则</label>
  <textarea id="rules" placeholder="hls ^http://example\.com/live/\d+${'$'}&#10;ts  ^http://example\.com/ts/"></textarea>
  <small>一行一条，格式「类型 正则」。类型可为 hls / ts，正则只要在地址里命中就生效（含查询串），想限定整串就写 ^ 与 ${'$'}。
  命中的地址让播放器跳过「按后缀猜格式」，专治地址不带 .m3u8 或后缀与实际容器不符的源。
  以 # 开头的行是注释。</small>
</div>

<div class="card">
  <label for="compat">订阅兼容模式</label>
  <select id="compat">
    <option value="STANDARD">标准（裸标识地址，本机播放最快）</option>
    <option value="RELAY">兼容（地址带 .m3u8，极影视等需要）</option>
    <option value="RELAY_FULL">全代理（连分片也转发，兼容老盒子）</option>
  </select>
  <small>只影响内置订阅下发的地址形态，本 App 自己播用「标准」即可。</small>
</div>

<div class="card">
  <label for="vodproxy">点播出站代理</label>
  <input id="vodproxy" placeholder="留空 = 直连；例：http://192.168.1.2:7890 或 socks5h://host:1080"/>
  <small>只给 girigiri 爱动漫这一个需要绕境的采集源用，其余 22 个内置采集源始终直连、不受这个代理影响，也不影响直播。推荐 http://host:port（socks5 可能握手超时）。保存后回点播源页确认「girigiri爱动漫」已开启；若 girigiri 搜索/详情异常，清空这里保存即恢复直连。</small>
</div>

<div class="card">
  <label for="release">更新源地址</label>
  <input id="release" placeholder="留空 = 不做检查更新"/>
  <small>两种写法：目录形式（https://raw.githubusercontent.com/owner/repo/main）会按更新通道去找
  tv-stable.json / tv-beta.json / tv-dev.json；含 /releases 的直链
  （https://api.github.com/repos/owner/repo/releases/latest）原样使用、不分通道。
  留空则启动时完全不检查、也不报错。</small>
</div>

<div class="card">
  <label for="repo">代码仓库地址</label>
  <input id="repo" placeholder="留空 = 关于页不显示该条目"/>
  <small>关于页的「代码仓库」条目与二维码用它。没有对外发布仓库就留空。</small>
</div>

<div class="card">
  <label for="ghproxy">GitHub 加速前缀</label>
  <input id="ghproxy" placeholder="留空 = 直连"/>
  <small>只在下载更新包时拼在地址前面。原先内置的 ghp.ci 已停服（连接直接失败），
  所以默认留空直连；国内网络较慢时可填一个可用的加速站，结尾带不带斜杠都行。</small>
</div>

<div class="card">
  <label for="nodeupdate">聚合引擎在线导入地址</label>
  <input id="nodeupdate" placeholder="留空 = 不在线导入；例：https://example.com/engine-src.zip"/>
  <small>电视端「设置 / 应用 / 聚合服务状态 → 从地址导入」会下载这个 zip 并安装为聚合引擎。
  建议同时填写下面的 SHA256，防止下载到半包。</small>
</div>

<div class="card">
  <label for="nodesha">在线导入包 SHA256</label>
  <input id="nodesha" placeholder="留空 = 不校验"/>
  <small>64 位十六进制。填了但校验不符时导入会拒绝执行。</small>
</div>

<button id="save">保存</button>
<div id="msg"></div>

<script>
(function () {
  var msg = document.getElementById('msg');
  function say(text, ok) {
    msg.textContent = text;
    msg.style.color = ok ? '#2e7d32' : '#c62828';
  }
  function engineStatus() {
    fetch('/api/node-engine/status').then(function (r) { return r.json(); }).then(function (s) {
      var text;
      if (s.installed) {
        var when = s.importedAt ? new Date(s.importedAt).toLocaleString() : '';
        text = '已安装 v' + (s.version || '?') + ' · ' + (s.source || '') + (when ? ' · ' + when : '');
        if (!s.matchesCompatible) text += '（与 App 依赖不匹配，可能起不来）';
      } else {
        text = '未安装（聚合服务不会启动）';
      }
      document.getElementById('enginestatus').textContent = text;
      var c = document.getElementById('enginecompat');
      if (s.compatibleVersion) {
        c.textContent = '当前 App 依赖对应 v' + s.compatibleVersion +
          '：建议导入同一版本；更新版本可能新增依赖，导入会提示「依赖不完整」，换回该版本即可。';
        c.style.color = '#8a5b00';
      } else {
        c.textContent = '';
      }
    }).catch(function (e) {
      document.getElementById('enginestatus').textContent = '读取状态失败：' + e;
    });
  }
  engineStatus();

  function load() {
    fetch('/api/configs').then(function (r) { return r.json(); }).then(function (c) {
      document.getElementById('proxy').value = c.nodeProxyUrl || '';
      document.getElementById('rules').value = c.mediaStreamRules || '';
      document.getElementById('release').value = c.updateReleaseBaseUrl || '';
      document.getElementById('repo').value = c.appRepoUrl || '';
      document.getElementById('ghproxy').value = c.githubProxy || '';
      document.getElementById('nodeupdate').value = c.nodeUpdateUrl || '';
      document.getElementById('nodesha').value = c.nodeUpdateSha256 || '';
      document.getElementById('vodproxy').value = c.vodProxyUrl || '';
      var mode = c.subscriptionCompatMode || 'STANDARD';
      var sel = document.getElementById('compat');
      for (var i = 0; i < sel.options.length; i++) {
        if (sel.options[i].value === mode) { sel.selectedIndex = i; break; }
      }
    }).catch(function (e) { say('读取配置失败：' + e, false); });
  }
  document.getElementById('save').addEventListener('click', function () {
    var btn = this;
    btn.disabled = true;
    say('保存中…', true);
    var payload = {
      nodeProxyUrl: document.getElementById('proxy').value.trim(),
      mediaStreamRules: document.getElementById('rules').value,
      subscriptionCompatMode: document.getElementById('compat').value,
      updateReleaseBaseUrl: document.getElementById('release').value.trim(),
      appRepoUrl: document.getElementById('repo').value.trim(),
      githubProxy: document.getElementById('ghproxy').value.trim(),
      nodeUpdateUrl: document.getElementById('nodeupdate').value.trim(),
      nodeUpdateSha256: document.getElementById('nodesha').value.trim()
    };
    fetch('/api/configs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    }).then(function (r) {
      return fetch('/api/node-update?url=' + encodeURIComponent(payload.nodeUpdateUrl) +
        '&sha256=' + encodeURIComponent(payload.nodeUpdateSha256), {
        method: 'POST'
      }).then(function (nr) {
        if (!r.ok) throw new Error('配置保存失败 HTTP ' + r.status);
        if (!nr.ok) throw new Error('热更地址保存失败 HTTP ' + nr.status);
        return fetch('/api/vod-proxy?url=' + encodeURIComponent(document.getElementById('vodproxy').value.trim()), {
          method: 'POST'
        }).then(function (vr) {
          if (!vr.ok) throw new Error('点播代理保存失败 HTTP ' + vr.status);
          say('已保存。若改了聚合服务代理，请回电视重启一次聚合服务。', true);
        });
      });
    }).catch(function (e) {
      say('保存失败：' + e, false);
    }).then(function () { btn.disabled = false; });
  });
  document.getElementById('engineurlimp').addEventListener('click', function () {
    var u = document.getElementById('engineurl').value.trim();
    if (!u) { say('请先填源码 zip 地址或仓库 owner/repo', false); return; }
    say('正在下载并导入，源码较大时需要一会儿…', true);
    fetch('/api/node-engine/import-url?url=' + encodeURIComponent(u), { method: 'POST' })
      .then(function (r) { return r.json().then(function (j) { if (!r.ok) throw new Error(j.error || ('HTTP ' + r.status)); return j; }); })
      .then(function (j) { say('已导入：v' + (j.version || '?') + (j.matchesCompatible ? '（与依赖匹配）' : '（注意：与 App 依赖 v' + (j.compatibleVersion || '?') + ' 不匹配）') + '，正在重启聚合服务', true); setTimeout(engineStatus, 6000); })
      .catch(function (e) { say('导入失败：' + e.message, false); });
  });

  document.getElementById('enginefileimp').addEventListener('click', function () {
    var f = document.getElementById('enginefile').files[0];
    if (!f) { say('请先选择源码 zip 文件', false); return; }
    var fd = new FormData();
    fd.append('file', f, f.name || 'engine.zip');
    say('上传中…', true);
    fetch('/api/node-engine/import', { method: 'POST', body: fd })
      .then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); say('已上传，正在安装；稍后会自动重启聚合服务', true); setTimeout(engineStatus, 10000); })
      .catch(function (e) { say('上传失败：' + e.message, false); });
  });

  document.getElementById('engineremove').addEventListener('click', function () {
    if (!confirm('确定移除已导入的聚合引擎？聚合服务会停止，依赖保留。')) return;
    fetch('/api/node-engine/remove', { method: 'POST' })
      .then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); say('已移除引擎', true); setTimeout(engineStatus, 2000); })
      .catch(function (e) { say('移除失败：' + e.message, false); });
  });

  load();
})();
</script>
</body>
</html>
    """.trimIndent()
}
