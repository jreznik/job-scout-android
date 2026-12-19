package cz.jobscout.app.server

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import cz.jobscout.app.data.JobScoutRepository
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.security.SafeUrlValidator
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import java.net.Inet4Address
import java.net.NetworkInterface

class LocalWifiServer(
    port: Int,
    private val repository: JobScoutRepository,
    private val mcpEnabledProvider: () -> Boolean = { false },
    private val mcpTokenProvider: () -> String? = { null },
    serverVersion: String = repository.getAppVersionName()
) : NanoHTTPD(port) {

    private val mcpHandler = McpServerHandler(
        backend = RepositoryMcpBackend(repository),
        serverVersion = serverVersion,
        isEnabled = mcpEnabledProvider,
        expectedTokenProvider = mcpTokenProvider
    )

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        val method = session.method

        return try {
            when {
                uri == "/mcp" || uri == "/mcp/" -> handleMcpRequest(session, method)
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
                    val note = body["note"].orEmpty().take(2000)
                    if (id.isNotBlank()) runBlocking { repository.updateNote(id, note) }
                    newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
                }
                uri == "/api/hide" && method == Method.POST -> {
                    val id = readParam(session, "id")
                    if (id.isNotBlank()) runBlocking { repository.hideJob(id) }
                    newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
                }
                uri == "/api/blacklist" && method == Method.POST -> {
                    val company = readParam(session, "company").take(160)
                    if (company.isNotBlank()) runBlocking { repository.blacklistCompany(company) }
                    newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}")
                }
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Nenalezeno")
            }
        } catch (_: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain; charset=utf-8", "Interní chyba serveru.")
        }
    }

    private fun handleMcpRequest(session: IHTTPSession, method: Method): Response {
        val authHeader = session.headers.entries
            .firstOrNull { it.key.equals("authorization", ignoreCase = true) }
            ?.value
        val rawBody = if (method == Method.POST) {
            val files = mutableMapOf<String, String>()
            session.parseBody(files)
            files["postData"].orEmpty()
        } else {
            null
        }
        val mcpResponse = runBlocking {
            mcpHandler.handleRequest(
                httpMethod = method.name,
                authorizationHeader = authHeader,
                body = rawBody
            )
        }
        val status = toNanoStatus(mcpResponse.statusCode)
        return newFixedLengthResponse(status, mcpResponse.contentType, mcpResponse.body).apply {
            mcpResponse.headers.forEach { (k, v) -> addHeader(k, v) }
        }
    }

    private fun toNanoStatus(code: Int): Response.IStatus = when (code) {
        200 -> Response.Status.OK
        202 -> Response.Status.ACCEPTED
        204 -> Response.Status.NO_CONTENT
        400 -> Response.Status.BAD_REQUEST
        401 -> Response.Status.UNAUTHORIZED
        403 -> Response.Status.FORBIDDEN
        404 -> Response.Status.NOT_FOUND
        405 -> Response.Status.METHOD_NOT_ALLOWED
        else -> Response.Status.INTERNAL_ERROR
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
        val arr = JsonArray()
        for (j in jobs) {
            val portalName = PortalId.fromId(j.portalId)?.displayName ?: j.portalId
            val safeUrl = SafeUrlValidator.sanitizeWebUrl(j.url, allowHttp = true) ?: ""
            arr.add(JsonObject().apply {
                addProperty("id", j.id)
                addProperty("portal", portalName)
                addProperty("title", j.title)
                addProperty("company", j.company)
                addProperty("location", j.location)
                addProperty("salary", j.salaryText)
                addProperty("url", safeUrl)
                addProperty("homeOffice", j.hasHomeOffice)
                addProperty("favorite", j.isFavorite)
                addProperty("note", j.userNote)
            })
        }
        return arr.toString()
    }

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
    <p class="sub">Přehled nabídek z telefonu po domácí Wi-Fi</p>
    <div class="tabs">
      <button class="tab active" id="tab-all" type="button">Nabídky</button>
      <button class="tab" id="tab-fav" type="button">Oblíbené</button>
      <input class="search" id="search" type="search" placeholder="Hledat v nabídkách..." />
    </div>
  </div>
</header>
<main class="wrap" id="list"></main>
<script>
let currentTab = 'all';
let jobs = [];

document.getElementById('tab-all').addEventListener('click', () => setTab('all'));
document.getElementById('tab-fav').addEventListener('click', () => setTab('favorites'));
document.getElementById('search').addEventListener('input', () => render());

function setTab(t) {
  currentTab = t;
  document.getElementById('tab-all').classList.toggle('active', t === 'all');
  document.getElementById('tab-fav').classList.toggle('active', t === 'favorites');
  load();
}

async function load() {
  const res = await fetch('/api/jobs?tab=' + encodeURIComponent(currentTab));
  jobs = await res.json();
  render();
}

async function postForm(url, data) {
  const body = new URLSearchParams(data);
  await fetch(url, { method: 'POST', body });
  await load();
}

function safeHref(u) {
  if (typeof u !== 'string') return '#';
  const trimmed = u.trim();
  return (trimmed.startsWith('https://') || trimmed.startsWith('http://')) ? trimmed : '#';
}

function render() {
  const q = (document.getElementById('search').value || '').toLowerCase().trim();
  const filtered = jobs.filter(j => {
    if (!q) return true;
    return (j.title + ' ' + j.company + ' ' + j.location + ' ' + j.salary).toLowerCase().includes(q);
  });
  const el = document.getElementById('list');
  el.textContent = '';
  if (!filtered.length) {
    const empty = document.createElement('div');
    empty.className = 'empty';
    empty.textContent = 'Zatím tu nejsou žádné odpovídající nabídky.';
    el.appendChild(empty);
    return;
  }
  for (const j of filtered) {
    const card = document.createElement('div');
    card.className = 'card';

    const row = document.createElement('div');
    row.className = 'row';
    const headerWrap = document.createElement('div');
    const a = document.createElement('a');
    a.className = 'title';
    a.href = safeHref(j.url);
    a.target = '_blank';
    a.rel = 'noopener noreferrer';
    a.textContent = j.title || '';
    headerWrap.appendChild(a);

    const meta = document.createElement('div');
    meta.className = 'meta';
    meta.textContent = (j.company || 'Zaměstnavatel neuveden') + (j.location ? ' · ' + j.location : '') + ' · ' + (j.portal || '');
    headerWrap.appendChild(meta);
    row.appendChild(headerWrap);
    card.appendChild(row);

    const badges = document.createElement('div');
    badges.className = 'badges';
    if (j.homeOffice) {
      const b = document.createElement('span');
      b.className = 'badge ho';
      b.textContent = 'Home office';
      badges.appendChild(b);
    }
    if (j.salary) {
      const b = document.createElement('span');
      b.className = 'badge salary';
      b.textContent = j.salary;
      badges.appendChild(b);
    }
    card.appendChild(badges);

    const actions = document.createElement('div');
    actions.className = 'actions';
    const favBtn = document.createElement('button');
    favBtn.type = 'button';
    favBtn.className = 'btn' + (j.favorite ? ' fav' : '');
    favBtn.textContent = j.favorite ? '★ V oblíbených' : '☆ Uložit do oblíbených';
    favBtn.addEventListener('click', () => postForm('/api/favorite', { id: j.id }));
    actions.appendChild(favBtn);

    const hideBtn = document.createElement('button');
    hideBtn.type = 'button';
    hideBtn.className = 'btn';
    hideBtn.textContent = 'Skrýt';
    hideBtn.addEventListener('click', () => postForm('/api/hide', { id: j.id }));
    actions.appendChild(hideBtn);

    if (j.company) {
      const blBtn = document.createElement('button');
      blBtn.type = 'button';
      blBtn.className = 'btn';
      blBtn.textContent = 'Blokovat firmu';
      blBtn.addEventListener('click', () => postForm('/api/blacklist', { company: j.company }));
      actions.appendChild(blBtn);
    }
    card.appendChild(actions);

    if (j.favorite) {
      const ta = document.createElement('textarea');
      ta.className = 'note';
      ta.rows = 2;
      ta.placeholder = 'Vlastní poznámka...';
      ta.value = j.note || '';
      ta.addEventListener('blur', () => postForm('/api/note', { id: j.id, note: ta.value }));
      card.appendChild(ta);
    }
    el.appendChild(card);
  }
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
