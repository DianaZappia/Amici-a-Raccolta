/* Event page: entering your own availability, volleyball sign-up and viewing the results. */
(() => {
  const app = document.getElementById('app');
  const eventId = app.dataset.eventId;
  const $ = (id) => document.getElementById(id);
  const el = (tag, cls, text) => Grid.el(tag, cls, text);
  const table = $('grid');
  const statusEl = $('save-status');
  const euro = (n) => Number(n).toLocaleString('it-IT', { style: 'currency', currency: 'EUR' });
  const num = (n) => Number(n).toLocaleString('it-IT');

  const MEMBERSHIP = {
    MEMBER: { short: 'Tesserato/a', label: 'Sono tesserato/a', extra: () => 'solo la quota del campo' },
    DAILY: { short: 'Giornaliero', label: 'Non sono tesserato/a: pago il giornaliero', extra: (v) => `campo + ${euro(v.dailyFee)} di tesseramento giornaliero` },
    NEW_MEMBER: { short: 'Si tessera', label: 'Non sono tesserato/a: mi tessero', extra: (v) => `campo + ${euro(v.membershipFee)} di tessera; dalla prossima volta paghi solo il campo` },
  };

  let data = null;          // latest server response
  let selected = new Set(); // slots where I am available (local source of truth)
  let registered = false;   // the server had my answer at the last sync
  let mode = 'vote';
  let version = 0;          // incremented on every local change
  let savedVersion = 0;
  let saving = false, saveTimer = null, retryTimer = null;
  let detailSlotId = null;
  let focusId = null;       // admin: person whose availabilities are highlighted in the results

  // ---------- server ----------
  async function api(method, url, body) {
    const res = await fetch(url, {
      method,
      headers: { Accept: 'application/json', ...(body ? { 'Content-Type': 'application/json' } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    });
    if (res.status === 401) { location.href = '/login?next=' + encodeURIComponent(location.pathname); throw new Error('401'); }
    let json = null;
    try { json = await res.json(); } catch { /* empty body */ }
    return { ok: res.ok, status: res.status, json };
  }

  function accept(fresh) {
    data = fresh;
    registered = data.participants.some((p) => p.id === data.me.id);
  }

  async function load() {
    const r = await api('GET', `/api/events/${eventId}`);
    if (!r.ok) { setStatus('Errore nel caricamento, ricarica la pagina.', 'error'); return; }
    accept(r.json);
    selected = new Set(data.mySlotIds);
    version = savedVersion = 0;
    mode = data.votingOpen ? 'vote' : 'results';
    render();
  }

  /** Handles {code, message} errors from the API. Returns true if handled. */
  function handleError(r) {
    const code = r.json && r.json.code;
    const message = (r.json && r.json.message) || 'Errore, riprova.';
    if (code === 'REMOVED') {
      clearTimeout(saveTimer); clearTimeout(retryTimer);
      showNotice(message);
      setStatus('', 'ok');
      load(); // forget the local state: if the person votes again, they join again
      return true;
    }
    if (code === 'MEMBERSHIP_REQUIRED') { askMembership(); setStatus(message, 'error'); return true; }
    if (r.status >= 400 && r.status < 500) { setStatus(message, 'error'); showNotice(message); return true; }
    return false;
  }

  const me = () => data.me.id;
  const vb = () => data.volleyball;
  const needsMembership = () => vb() && !vb().myMembership;
  const hasResponded = () => version > 0 || registered;

  /** Participants, including me as soon as I start filling in. */
  function people() {
    const list = data.participants.slice();
    if (!list.some((p) => p.id === me()) && hasResponded()) list.push(data.me);
    return list.sort((a, b) => a.name.localeCompare(b.name, 'it'));
  }

  /** Ids of people available in a slot, including my unsaved local changes. */
  function availableIn(slotId) {
    const ids = (data.availability[slotId] || []).filter((id) => id !== me());
    if (selected.has(slotId)) ids.push(me());
    return ids;
  }

  const allSlots = () => data.days.flatMap((d) => d.slots.map((s) => ({ slot: s, day: d })));

  // ---------- autosave ----------
  function changed() {
    version++;
    setStatus('Modifiche non salvate…', 'pending');
    clearTimeout(saveTimer);
    saveTimer = setTimeout(save, 600);
    renderSide();
  }

  async function save() {
    if (saving) { clearTimeout(saveTimer); saveTimer = setTimeout(save, 300); return; }
    clearTimeout(retryTimer);
    saving = true;
    const sentVersion = version;
    setStatus('Salvataggio…', 'pending');
    try {
      const r = await api('PUT', `/api/events/${eventId}/availability`, { slotIds: [...selected], registered });
      if (!r.ok) {
        if (handleError(r)) return;
        throw new Error(String(r.status));
      }
      accept(r.json); // "selected" stays the local source of truth
      savedVersion = sentVersion;
      if (savedVersion === version) setStatus('Salvato ✓', 'ok');
      renderSide();
      if (mode === 'results') table._grid.repaint();
    } catch (e) {
      if (e.message === '401') return;
      setStatus('Errore di rete, riprovo…', 'error');
      retryTimer = setTimeout(save, 3000);
    } finally {
      saving = false;
    }
  }

  function setStatus(text, kind) {
    statusEl.textContent = text;
    statusEl.dataset.kind = kind;
  }

  function showNotice(text) {
    const n = $('notice');
    n.textContent = text;
    n.hidden = false;
    n.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }

  window.addEventListener('beforeunload', (e) => {
    if (version !== savedVersion) { e.preventDefault(); e.returnValue = ''; }
  });

  // ---------- changes ----------
  function setMany(slotIds, value) {
    if (!data.votingOpen) return;
    if (needsMembership()) { askMembership(); return; }
    let any = false;
    for (const id of slotIds) {
      if (selected.has(id) !== value) {
        value ? selected.add(id) : selected.delete(id);
        any = true;
        const c = table._grid.cells.get(id);
        if (c) paintVote(c);
      }
    }
    if (any) changed();
  }

  /** Selects the whole group unless it is fully selected, otherwise clears it. */
  const toggleGroup = (ids) => setMany(ids, !ids.every((id) => selected.has(id)));

  // ---------- volleyball membership ----------
  function askMembership() {
    const box = $('membership');
    box.classList.add('attention');
    box.scrollIntoView({ behavior: 'smooth', block: 'center' });
    setTimeout(() => box.classList.remove('attention'), 1500);
  }

  async function chooseMembership(m) {
    const r = await api('PUT', `/api/events/${eventId}/membership`, { membership: m, registered });
    if (!r.ok) { handleError(r); return; }
    $('notice').hidden = true;
    accept(r.json);
    renderMembership();
    renderSide();
  }

  function renderMembership() {
    const v = vb();
    const box = $('membership');
    box.hidden = !v || (!data.votingOpen && !v.myMembership);
    if (box.hidden) return;

    const mine = v.roster.find((r) => r.id === me());
    $('membership-hint').textContent = v.myMembership
      ? 'Puoi cambiare la risposta finché le votazioni sono aperte.'
      : (v.suggestedMembership === 'MEMBER'
        ? "Risultavi tesserato/a l'ultima volta: conferma per partecipare."
        : 'Rispondi per partecipare: serve a calcolare la tua quota.');

    const choices = $('membership-choices');
    choices.innerHTML = '';
    for (const [key, m] of Object.entries(MEMBERSHIP)) {
      const b = el('button', 'choice');
      b.type = 'button';
      b.disabled = !data.votingOpen;
      b.classList.toggle('on', v.myMembership === key);
      b.classList.toggle('suggested', !v.myMembership && v.suggestedMembership === key);
      b.setAttribute('aria-pressed', v.myMembership === key);
      b.appendChild(el('strong', null, m.label));
      const fee = key === 'MEMBER' ? v.share : Number(v.share) + Number(key === 'DAILY' ? v.dailyFee : v.membershipFee);
      b.appendChild(el('span', 'fee', euro(fee)));
      b.appendChild(el('small', 'muted', m.extra(v)));
      b.addEventListener('click', () => chooseMembership(key));
      choices.appendChild(b);
    }

    const fee = $('my-fee');
    fee.textContent = '';
    if (mine) {
      fee.textContent = `La tua quota: ${euro(mine.fee)}`;
      if (!mine.confirmed) {
        const pos = v.roster.filter((r) => !r.confirmed).findIndex((r) => r.id === me()) + 1;
        fee.textContent += ` — sei in lista d'attesa (posizione ${pos}): i posti sono ${v.people}.`;
      }
    }
  }

  // ---------- rendering ----------
  function paintVote(c) {
    const on = selected.has(c.slot.id);
    c.td.classList.toggle('on', on);
    c.btn.setAttribute('aria-pressed', on);
    c.btn.textContent = on ? '✓' : '';
  }

  function paintResult(c) {
    const total = people().length;
    const n = availableIn(c.slot.id).length;
    c.td.classList.toggle('all', total > 0 && n === total);
    c.td.classList.toggle('zero', n === 0);
    c.td.classList.toggle('mine', selected.has(c.slot.id));
    c.td.classList.toggle('selected', c.slot.id === detailSlotId);
    const focused = focusId != null && availableIn(c.slot.id).includes(focusId);
    c.td.classList.toggle('focus-on', focusId != null && focused);
    c.td.classList.toggle('focus-off', focusId != null && !focused);
    c.td.style.setProperty('--p', total ? n / total : 0);
    c.btn.textContent = n ? String(n) : '';
    c.btn.setAttribute('aria-label', `${c.day.label} ${c.slot.start}–${c.slot.end}: ${n} su ${total} disponibili`);
  }

  function render() {
    $('final').hidden = !data.finalLabel;
    $('final').textContent = data.finalLabel ? `📌 Data fissata: ${data.finalLabel}` : '';
    document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.dataset.mode === mode));
    $('vote-help').hidden = mode !== 'vote';
    $('results-help').hidden = mode !== 'results';
    table.classList.toggle('results', mode === 'results');
    table.classList.toggle('vote', mode === 'vote');

    if (mode === 'vote') {
      Grid.build(table, data, {
        paint: paintVote,
        onCell: (c) => setMany([c.slot.id], !selected.has(c.slot.id)),
        onRow: (day) => toggleGroup(day.slots.map((s) => s.id)),
        onCol: (time) => toggleGroup(allSlots().filter((x) => x.slot.start === time).map((x) => x.slot.id)),
        dragValue: (c) => !selected.has(c.slot.id),
        onDrag: (c, value) => setMany([c.slot.id], value),
      });
      $('detail').hidden = true;
    } else {
      Grid.build(table, data, { paint: paintResult, onCell: showDetail });
      if (detailSlotId != null) showDetail(table._grid.cells.get(detailSlotId));
    }
    renderMembership();
    renderSide();
  }

  /** Teams, once the admin generated them: visible to everybody. */
  function renderTeams() {
    const v = vb();
    const box = $('teams-public');
    box.hidden = !v || !v.teamsReady;
    if (box.hidden) return;
    const list = $('teams-public-list');
    list.innerHTML = '';
    for (const t of [1, 2]) {
      const col = el('div', 'team');
      col.appendChild(el('h3', null, 'Squadra ' + (t === 1 ? 'A' : 'B')));
      const ul = el('ul');
      v.roster.filter((r) => r.team === t).forEach((r) => ul.appendChild(el('li', r.id === me() ? 'me' : null, r.name)));
      col.appendChild(ul);
      list.appendChild(col);
    }
  }

  function renderSide() {
    renderTeams();
    renderPeople();
    renderBest(people());
    renderFocus();
    $('grid-wrap').classList.toggle('locked', mode === 'vote' && !!needsMembership() && data.votingOpen);
  }

  /** Participant list; for the admin, every row (except the admin) has a "Rimuovi" button. */
  function renderPeople() {
    const v = vb();
    const ul = $('people');
    ul.innerHTML = '';

    if (v) {
      $('people-title').textContent = 'Iscritti';
      $('people-count').textContent = `${Math.min(v.roster.length, v.people)}/${v.people}`;
      const costs = $('costs');
      costs.hidden = false;
      costs.textContent = `Campo ${euro(v.courtTotal)} (${euro(v.courtHourlyCost)}/h × ${num(v.courtHours)} h) ÷ ${v.people} persone = ` +
        `${euro(v.share)} a testa. Non tesserati: +${euro(v.dailyFee)} giornaliero, oppure +${euro(v.membershipFee)} per fare la tessera.`;
      let waitingShown = false;
      v.roster.forEach((r, i) => {
        if (!r.confirmed && !waitingShown) { ul.appendChild(el('li', 'separator', "Lista d'attesa")); waitingShown = true; }
        const li = personRow(r, `${i + 1}.`);
        const info = el('span', 'person-info');
        if (data.isAdmin && !r.admin) info.appendChild(membershipSelect(r));
        else info.appendChild(el('span', 'tag', r.membership ? MEMBERSHIP[r.membership].short : '—'));
        info.appendChild(el('span', 'fee', euro(r.fee)));
        li.insertBefore(info, li.querySelector('.remove'));
        ul.appendChild(li);
      });
      const confirmed = v.roster.filter((r) => r.confirmed);
      if (confirmed.length) {
        const total = confirmed.reduce((s, r) => s + Number(r.fee), 0);
        ul.appendChild(el('li', 'total', `Totale quote dei confermati: ${euro(total)}`));
      }
      if (!v.roster.length) ul.appendChild(el('li', 'muted', 'Ancora nessuno.'));
      return;
    }

    const list = people();
    $('people-title').textContent = 'Hanno risposto';
    $('people-count').textContent = list.length;
    $('costs').hidden = true;
    if (!list.length) ul.appendChild(el('li', 'muted', 'Ancora nessuno.'));
    for (const p of list) ul.appendChild(personRow(p));
  }

  function personRow(p, prefix) {
    const li = el('li', 'person');
    if (p.id === me()) li.classList.add('me');
    const label = (prefix ? prefix + ' ' : '') + p.name + (p.admin ? ' (admin)' : '');
    if (data.isAdmin) {
      // Admin: tap a name to highlight that person's cells in the results grid
      const nameBtn = el('button', 'person-name person-btn', label);
      nameBtn.type = 'button';
      nameBtn.title = 'Mostra le sue disponibilità nella tabella';
      nameBtn.setAttribute('aria-pressed', focusId === p.id);
      if (focusId === p.id) li.classList.add('focused');
      nameBtn.addEventListener('click', () => focusPerson(focusId === p.id ? null : p));
      li.appendChild(nameBtn);
    } else {
      li.appendChild(el('span', 'person-name', label));
    }
    const registeredOnServer = data.participants.some((x) => x.id === p.id);
    if (data.isAdmin && !p.admin && registeredOnServer) {
      const b = el('button', 'remove small-danger', 'Rimuovi');
      b.type = 'button';
      b.addEventListener('click', () => removePerson(p));
      li.appendChild(b);
    }
    return li;
  }

  // ---------- admin: one person's availabilities ----------
  function focusPerson(p) {
    focusId = p ? p.id : null;
    if (p && mode !== 'results') { mode = 'results'; render(); } // render() repaints and redraws the bar
    else { table._grid.repaint(); renderSide(); }
    if (p) $('grid-wrap').scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  function renderFocus() {
    const bar = $('focus-bar');
    const person = focusId != null && people().find((p) => p.id === focusId);
    if (focusId != null && !person) focusId = null; // e.g. the person was removed
    table.classList.toggle('focusing', mode === 'results' && focusId != null);
    bar.hidden = mode !== 'results' || focusId == null;
    if (bar.hidden) return;

    const mine = allSlots().filter((x) => availableIn(x.slot.id).includes(focusId));
    bar.innerHTML = '';
    const head = el('div', 'focus-head');
    head.appendChild(el('strong', null, `Disponibilità di ${person.name}: `));
    head.appendChild(document.createTextNode(mine.length === 1 ? '1 fascia' : `${mine.length} fasce`));
    const clear = el('button', 'button small', 'Mostra tutti');
    clear.type = 'button';
    clear.addEventListener('click', () => focusPerson(null));
    head.appendChild(clear);
    bar.appendChild(head);

    if (mine.length) {
      const details = el('details');
      details.appendChild(el('summary', null, 'Elenco delle fasce'));
      const ul = el('ul', 'focus-list');
      for (const x of mine) ul.appendChild(el('li', null, `${x.day.label}, ${x.slot.start}–${x.slot.end}`));
      details.appendChild(ul);
      bar.appendChild(details);
    } else {
      bar.appendChild(el('p', 'muted', 'Non ha segnato nessuna fascia.'));
    }
  }

  function membershipSelect(r) {
    const s = el('select', 'membership-select');
    s.setAttribute('aria-label', `Tessera di ${r.name}`);
    if (!r.membership) s.appendChild(el('option', null, '—'));
    for (const [key, m] of Object.entries(MEMBERSHIP)) {
      const o = el('option', null, m.short);
      o.value = key;
      o.selected = r.membership === key;
      s.appendChild(o);
    }
    s.addEventListener('change', async () => {
      const res = await api('PUT', `/api/admin/events/${eventId}/participants/${r.id}/membership`, { membership: s.value });
      if (!res.ok) { handleError(res); return; }
      accept(res.json);
      render();
    });
    return s;
  }

  async function removePerson(p) {
    if (!confirm(`Rimuovere ${p.name} da questo evento?\nVerranno cancellate anche le sue disponibilità. Potrà comunque partecipare di nuovo.`)) return;
    const r = await api('DELETE', `/api/admin/events/${eventId}/participants/${p.id}`);
    if (!r.ok) { handleError(r); return; }
    accept(r.json);
    if (focusId === p.id) focusId = null;
    if (detailSlotId != null && mode === 'results') showDetail(table._grid.cells.get(detailSlotId));
    table._grid.repaint();
    renderSide();
  }

  function renderBest(list) {
    const total = list.length;
    const names = new Map(list.map((p) => [p.id, p.name]));
    const ranked = allSlots()
      .map((x, order) => ({ ...x, order, ids: availableIn(x.slot.id) }))
      .filter((x) => x.ids.length > 0)
      .sort((a, b) => b.ids.length - a.ids.length || a.order - b.order)
      .slice(0, 5);

    const box = $('best');
    box.hidden = total < 2 || ranked.length === 0;
    const ol = $('best-list');
    ol.innerHTML = '';
    for (const x of ranked) {
      const li = el('li');
      const n = x.ids.length;
      li.appendChild(el('strong', null, `${x.day.label}, ${x.slot.start}–${x.slot.end}`));
      const missing = list.filter((p) => !x.ids.includes(p.id)).map((p) => names.get(p.id));
      let text;
      if (n === total) { text = ' — ci siete tutti! 🎉'; li.className = 'all'; }
      else if (missing.length <= 3) text = ` — ${n}/${total} (manca: ${missing.join(', ')})`;
      else text = ` — ${n}/${total}`;
      li.appendChild(document.createTextNode(text));
      ol.appendChild(li);
    }
  }

  function showDetail(c) {
    if (!c) return;
    detailSlotId = c.slot.id;
    table._grid.repaint();
    const ids = new Set(availableIn(c.slot.id));
    const list = people();
    const yes = list.filter((p) => ids.has(p.id)).map((p) => p.name);
    const no = list.filter((p) => !ids.has(p.id)).map((p) => p.name);
    const box = $('detail');
    box.innerHTML = '';
    box.appendChild(el('h3', null, `${c.day.label}, ${c.slot.start}–${c.slot.end}`));
    box.appendChild(el('p', 'yes', `✅ Disponibili (${yes.length}): ${yes.join(', ') || 'nessuno'}`));
    box.appendChild(el('p', 'no', `❌ Non disponibili (${no.length}): ${no.join(', ') || 'nessuno'}`));
    box.hidden = false;
  }

  document.querySelectorAll('.tab').forEach((t) =>
    t.addEventListener('click', () => {
      if (t.dataset.mode === mode) return;
      mode = t.dataset.mode;
      render();
    }),
  );

  load();
})();
