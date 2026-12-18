package cz.jobscout.app.server

import cz.jobscout.app.data.JobScoutRepository
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.PortalId
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import java.net.Inet4Address
import java.net.NetworkInterface

class LocalWifiServer(
    port: Int,
    private val repository: JobScoutRepository
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        val method = session.method

        return try {
            when {
                uri == "/" && method == Method.GET -> {
                    newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", renderHtml())
                }
                uri == "/api/jobs" && method == Method.GET -> {
                    val onlyFavs = session.parameters["tab"]?.firstOrNull() == "favorites"
                    val jobs = runBlocking {
                        if (onlyFavs) repository.getFavoritesSync() else repository.getMatchingJobsSync()
                    }
                    newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", jobsToJson(jobs))
                }
                uri == "/api/favorite" && method == Method.POST -> {
                    val id = readParam(session, "id")
                    if (id.isNotBlank()) runBlocking { repository.toggleFavorite(id) }
                    newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
                }
                uri == "/api/note" && method == Method.POST -> {
                    val body = parseBodyParams(session)
                    val id = body["id"].orEmpty()
                    val note = body["note"].orEmpty()
                    if (id.isNotBlank()) runBlocking { repository.updateNote(id, note) }
                    newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
                }
                uri == "/api/hide" && method == Method.POST -> {
                    val id = readParam(session, "id")
                    if (id.isNotBlank()) runBlocking { repository.hideJob(id) }
                    newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
                }
                uri == "/api/blacklist" && method == Method.POST -> {
                    val company = readParam(session, "company")
                    if (company.isNotBlank()) runBlocking { repository.blacklistCompany(company) }
                    newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
                }
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Nenalezeno")
            }
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Chyba: ${e.message}")
        }
    }

    private fun parseBodyParams(session: IHTTPSession): Map<String, String> {
        val files = mutableMapOf<String, String>()
        session.parseBody(files)
        val merged = mutableMapOf<String, String>()
        session.parameters.forEach { (k, v) -> v.firstOrNull()?.let { merged[k] = it } }
        return merged
    }

    private fun readParam(session: IHTTPSession, key: String): String {
        val params = parseBodyParams(session)
        return params[key].orEmpty()
    }

    private fun jobsToJson(jobs: List<JobListingEntity>): String {
        val items = jobs.joinToString(",") { j ->
            val portalName = PortalId.fromId(j.portalId)?.displayName ?: j.portalId
            """{"id":"${esc(j.id)}","portal":"${esc(portalName)}","title":"${esc(j.title)}","company":"${esc(j.company)}","location":"${esc(j.location)}","salary":"${esc(j.salaryText)}","url":"${esc(j.url)}","homeOffice":${j.hasHomeOffice},"favorite":${j.isFavorite},"note":"${esc(j.userNote)}"}"""
        }
        return "[$items]"
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "")

    private fun renderHtml(): String = """<!doctype html>
<html lang="cs">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>Hledač práce — Windows prohlížeč</title>
<style>
  :root {
    --bg: #F8F7F4;
    --card: #FFFFFF;
    --border: #E6E2D8;
    --ink: #1F2421;
    --muted: #5C635E;
    --accent: #1B5E4B;
    --ho-bg: #E6F4EE;
    --ho-ink: #134E3A;
  }
  * { box-sizing: border-box; }
  body {
    margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    background: var(--bg); color: var(--ink); line-height: 1.5;
  }
  header {
    background: var(--card); border-bottom: 1px solid var(--border);
    padding: 20px 24px; position: sticky; top: 0; z-index: 10;
  }
  .wrap { max-width: 880px; margin: 0 auto; }
  h1 { margin: 0 0 6px; font-size: 24px; font-weight: 700; letter-spacing: -0.02em; }
  .sub { color: var(--muted); font-size: 15px; margin: 0 0 14px; }
  .tabs { display: flex; gap: 10px; flex-wrap: wrap; align-items: center; }
  .tab {
    border: 1px solid var(--border); background: var(--bg); color: var(--ink);
    padding: 9px 16px; border-radius: 10px; font-size: 15px; cursor: pointer; font-weight: 500;
  }
  .tab.active { background: var(--accent); color: #fff; border-color: var(--accent); }
  .search {
    margin-left: auto; padding: 9px 14px; border: 1px solid var(--border);
    border-radius: 10px; font-size: 15px; min-width: 240px; background: #fff;
  }
  main { padding: 24px; }
  .card {
    background: var(--card); border: 1px solid var(--border); border-radius: 14px;
    padding: 20px; margin-bottom: 14px;
  }
  .row { display: flex; justify-content: space-between; gap: 12px; align-items: flex-start; flex-wrap: wrap; }
  .title { font-size: 19px; font-weight: 700; color: var(--ink); text-decoration: none; }
  .title:hover { color: var(--accent); text-decoration: underline; }
  .meta { color: var(--muted); font-size: 15px; margin-top: 4px; }
  .badges { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 10px; }
  .badge {
    font-size: 13px; font-weight: 600; padding: 4px 10px; border-radius: 999px;
    border: 1px solid var(--border); background: var(--bg); color: var(--ink);
  }
  .badge.ho { background: var(--ho-bg); color: var(--ho-ink); border-color: #C7E6D8; }
  .badge.salary { background: #FBF6E8; color: #6B4E16; border-color: #EBDDB8; }
  .actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 14px; }
  button.btn {
    border: 1px solid var(--border); background: #fff; color: var(--ink);
    padding: 7px 13px; border-radius: 9px; font-size: 14px; cursor: pointer;
  }
  button.btn:hover { background: var(--bg); }
  button.btn.fav { border-color: var(--accent); color: var(--accent); font-weight: 600; }
  textarea.note {
    width: 100%; margin-top: 10px; padding: 10px; border: 1px solid var(--border);
    border-radius: 9px; font-family: inherit; font-size: 14px; resize: vertical;
  }
  .empty { text-align: center; padding: 48px 16px; color: var(--muted); font-size: 16px; }
</style>
</head>
<body>
<header>
  <div class="wrap">
    <h1>Hledač práce</h1>
    <p class="sub">Lokální zobrazení přes domácí Wi-Fi — data zůstávají jen ve vašem telefonu.</p>
    <div class="tabs">
      <button id="t-all" class="tab active" onclick="setTab('all')">Nabídky</button>
      <button id="t-fav" class="tab" onclick="setTab('favorites')">Oblíbené</button>
      <button id="t-ho" class="tab" onclick="toggleHo()">Jen Home office</button>
      <input id="q" class="search" placeholder="Hledat pozici, firmu, město..." oninput="render()" />
    </div>
  </div>
</header>
<main class="wrap">
  <div id="list"></div>
</main>
<script>
let tab = 'all', onlyHo = false, jobs = [];
async function load() {
  const res = await fetch('/api/jobs?tab=' + tab);
  jobs = await res.json();
  render();
}
function setTab(t) {
  tab = t;
  document.getElementById('t-all').classList.toggle('active', t === 'all');
  document.getElementById('t-fav').classList.toggle('active', t === 'favorites');
  load();
}
function toggleHo() {
  onlyHo = !onlyHo;
  document.getElementById('t-ho').classList.toggle('active', onlyHo);
  render();
}
async function toggleFav(id) {
  await fetch('/api/favorite?id=' + encodeURIComponent(id), { method: 'POST' });
  load();
}
async function hideJob(id) {
  await fetch('/api/hide?id=' + encodeURIComponent(id), { method: 'POST' });
  load();
}
async function blacklist(company) {
  if (!company) return;
  if (!confirm('Skrýt všechny nabídky firmy "' + company + '" a přidat ji na blacklist?')) return;
  await fetch('/api/blacklist?company=' + encodeURIComponent(company), { method: 'POST' });
  load();
}
async function saveNote(id, val) {
  await fetch('/api/note?id=' + encodeURIComponent(id) + '&note=' + encodeURIComponent(val), { method: 'POST' });
}
function escHtml(s) {
  return (s || '').replace(/[&<>"]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
}
function render() {
  const q = (document.getElementById('q').value || '').toLowerCase();
  const filtered = jobs.filter(j => {
    if (onlyHo && !j.homeOffice) return false;
    if (!q) return true;
    return (j.title + ' ' + j.company + ' ' + j.location + ' ' + j.salary).toLowerCase().includes(q);
  });
  const el = document.getElementById('list');
  if (!filtered.length) {
    el.innerHTML = '<div class="empty">Zatím tu nejsou žádné odpovídající nabídky.</div>';
    return;
  }
  el.innerHTML = filtered.map(j => '<div class="card">' +
    '<div class="row"><div>' +
      '<a class="title" href="' + escHtml(j.url) + '" target="_blank" rel="noopener">' + escHtml(j.title) + '</a>' +
      '<div class="meta">' + escHtml(j.company || 'Zaměstnavatel neuveden') + (j.location ? ' · ' + escHtml(j.location) : '') + ' · ' + escHtml(j.portal) + '</div>' +
    '</div></div>' +
    '<div class="badges">' +
      (j.homeOffice ? '<span class="badge ho">Home office</span>' : '') +
      (j.salary ? '<span class="badge salary">' + escHtml(j.salary) + '</span>' : '') +
    '</div>' +
    '<div class="actions">' +
      '<button class="btn ' + (j.favorite ? 'fav' : '') + '" onclick="toggleFav(\'' + j.id + '\')">' + (j.favorite ? '★ V oblíbených' : '☆ Uložit do oblíbených') + '</button>' +
      '<button class="btn" onclick="hideJob(\'' + j.id + '\')">Skrýt</button>' +
      (j.company ? '<button class="btn" onclick="blacklist(\'' + escHtml(j.company).replace(/'/g, '') + '\')">Blokovat firmu</button>' : '') +
    '</div>' +
    (j.favorite ? '<textarea class="note" rows="2" placeholder="Vlastní poznámka..." onblur="saveNote(\'' + j.id + '\', this.value)">' + escHtml(j.note) + '</textarea>' : '') +
  '</div>').join('');
}
load();
</script>
</body>
</html>"""

    companion object {
        fun getLocalWifiIpAddress(): String? {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList()
                    ?.filter { it.isUp && !it.isLoopback }
                    ?.flatMap { it.inetAddresses.toList() }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
            }.getOrNull()
        }
    }
}
