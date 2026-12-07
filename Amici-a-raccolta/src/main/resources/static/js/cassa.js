/* Admin cash desk for volleyball: who pays what (tick when paid), strong flags, teams. */
(() => {
  const eventId = document.getElementById('cassa').dataset.eventId;
  const $ = (id) => document.getElementById(id);
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };
  const euro = (n) => Number(n).toLocaleString('it-IT', { style: 'currency', currency: 'EUR' });
  let data = null;

  async function api(method, url, body) {
    const res = await fetch(url, {
      method,
      headers: { Accept: 'application/json', ...(body ? { 'Content-Type': 'application/json' } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    });
    if (res.status === 401) { location.href = '/login?next=' + encodeURIComponent(location.pathname); throw new Error('401'); }
    let json = null;
    try { json = await res.json(); } catch { /* empty body */ }
    return { ok: res.ok, json };
  }

  function notice(text) {
    $('notice').textContent = text || '';
    $('notice').hidden = !text;
  }

  /** Runs an admin call; on success shows the fresh view, on failure shows the message and reloads. */
  async function act(method, url, body) {
    const r = await api(method, url, body);
    if (r.ok) { notice(''); data = r.json; render(); return; }
    notice((r.json && r.json.message) || 'Errore, riprova.');
    load(false);
  }

  async function load(clear = true) {
    const r = await api('GET', `/api/admin/events/${eventId}`);
    if (!r.ok) { notice('Errore nel caricamento, ricarica la pagina.'); return; }
    if (clear) notice('');
    data = r.json;
    render();
  }

  function render() {
    const v = data.volleyball;
    const confirmed = v.roster.filter((r) => r.confirmed);
    const waiting = v.roster.filter((r) => !r.confirmed);
    const sum = (list) => list.reduce((s, r) => s + Number(r.fee), 0);
    const collected = sum(confirmed.filter((r) => r.paid));
    $('cassa-total').textContent = `Incassato ${euro(collected)} su ${euro(sum(confirmed))} · ` +
      `${confirmed.filter((r) => r.paid).length}/${confirmed.length} hanno pagato`;

    const ul = $('cassa-list');
    ul.innerHTML = '';
    if (!v.roster.length) ul.appendChild(el('li', 'muted', 'Ancora nessuno.'));
    confirmed.forEach((r, i) => ul.appendChild(row(r, `${i + 1}.`, true)));
    if (waiting.length) {
      ul.appendChild(el('li', 'separator', "Lista d'attesa"));
      waiting.forEach((r) => ul.appendChild(row(r, '', false)));
    }
    renderTeams(v, confirmed);
  }

  function row(r, prefix, canPay) {
    const li = el('li', 'cassa-row');
    li.classList.toggle('paid', !!r.paid);

    const label = el('label', 'cassa-pay');
    const box = el('input');
    box.type = 'checkbox';
    box.checked = !!r.paid;
    box.disabled = !canPay;
    box.setAttribute('aria-label', `${r.name} ha pagato`);
    box.addEventListener('change', () => act('PUT', `/api/admin/events/${eventId}/participants/${r.id}/paid`, { paid: box.checked }));
    label.appendChild(box);
    label.appendChild(el('span', 'cassa-name', (prefix ? prefix + ' ' : '') + r.name));
    li.appendChild(label);

    li.appendChild(el('span', 'fee', euro(r.fee)));

    const strong = el('button', 'strong-btn', r.strong ? '💪 Forte' : 'Non forte');
    strong.type = 'button';
    strong.classList.toggle('on', !!r.strong);
    strong.setAttribute('aria-pressed', !!r.strong);
    strong.title = 'Tocca per cambiare';
    strong.addEventListener('click', () => act('PUT', `/api/admin/events/${eventId}/participants/${r.id}/strong`, { strong: !r.strong }));
    li.appendChild(strong);

    if (!r.admin) {
      const rm = el('button', 'remove small-danger', 'Rimuovi');
      rm.type = 'button';
      rm.addEventListener('click', () => {
        if (!confirm(`Rimuovere ${r.name} da questo evento?\nVerranno cancellate anche le sue disponibilità.`)) return;
        act('DELETE', `/api/admin/events/${eventId}/participants/${r.id}`);
      });
      li.appendChild(rm);
    }
    return li;
  }

  function renderTeams(v, confirmed) {
    const btn = $('teams-btn');
    const full = confirmed.length >= v.people;
    btn.disabled = !full;
    btn.textContent = v.teamsReady ? 'Rigenera squadre' : 'Genera squadre';
    $('teams-hint').textContent = full
      ? 'Le squadre sono casuali ma con lo stesso numero di giocatori forti in ognuna. Le vedono tutti nella pagina dell\'evento.'
      : `Servono ${v.people} iscritti (ora ${confirmed.length}).`;
    btn.onclick = () => act('POST', `/api/admin/events/${eventId}/teams`);

    const box = $('teams');
    box.innerHTML = '';
    if (!v.teamsReady) return;
    for (const t of [1, 2]) {
      const members = confirmed.filter((r) => r.team === t);
      const col = el('div', 'team');
      col.appendChild(el('h3', null, `Squadra ${t === 1 ? 'A' : 'B'} (${members.length}, ${members.filter((m) => m.strong).length} forti)`));
      const ul = el('ul');
      members.forEach((m) => ul.appendChild(el('li', null, m.name + (m.strong ? ' 💪' : ''))));
      col.appendChild(ul);
      box.appendChild(col);
    }
  }

  load();
})();
