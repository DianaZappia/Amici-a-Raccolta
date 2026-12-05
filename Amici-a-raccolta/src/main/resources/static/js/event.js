/* Pagina evento: inserimento delle proprie disponibilita' e visualizzazione dei risultati. */
(() => {
  const app = document.getElementById('app');
  const eventId = app.dataset.eventId;
  const $ = (id) => document.getElementById(id);
  const table = $('grid');
  const statusEl = $('save-status');

  let data = null;          // ultima risposta del server
  let selected = new Set(); // slot in cui IO sono disponibile (verita' locale)
  let mode = 'vote';
  let version = 0;          // incrementa a ogni modifica locale
  let savedVersion = 0;
  let saving = false, saveTimer = null, retryTimer = null;
  let detailSlotId = null;

  // ---------- dati ----------
  async function load() {
    const res = await fetch(`/api/events/${eventId}`, { headers: { Accept: 'application/json' } });
    if (res.status === 401) { location.href = '/login?next=' + encodeURIComponent(location.pathname); return; }
    if (!res.ok) { statusEl.textContent = 'Errore nel caricamento, ricarica la pagina.'; return; }
    data = await res.json();
    selected = new Set(data.mySlotIds);
    mode = data.votingOpen ? 'vote' : 'results';
    render();
  }

  const me = () => data.me.id;
  const hasResponded = () => version > 0 || data.participants.some((p) => p.id === me());

  /** Partecipanti, includendo me appena inizio a compilare. */
  function people() {
    const list = data.participants.slice();
    if (!list.some((p) => p.id === me()) && hasResponded()) list.push(data.me);
    return list.sort((a, b) => a.name.localeCompare(b.name, 'it'));
  }

  /** Id dei disponibili in uno slot, con le mie modifiche locali non ancora salvate. */
  function availableIn(slotId) {
    const ids = (data.availability[slotId] || []).filter((id) => id !== me());
    if (selected.has(slotId)) ids.push(me());
    return ids;
  }

  const allSlots = () => data.days.flatMap((d) => d.slots.map((s) => ({ slot: s, day: d })));

  // ---------- salvataggio automatico ----------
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
      const res = await fetch(`/api/events/${eventId}/availability`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ slotIds: [...selected] }),
      });
      if (res.status === 401) { setStatus('Sessione scaduta: rientra per salvare.', 'error'); return; }
      if (res.status === 409) { setStatus('Le votazioni sono state chiuse.', 'error'); return; }
      if (!res.ok) throw new Error(res.status);
      const fresh = await res.json();
      data = fresh; // "selected" resta la verita' locale
      savedVersion = sentVersion;
      if (savedVersion === version) setStatus('Salvato ✓', 'ok');
      renderSide();
      if (mode === 'results') table._grid.repaint();
    } catch (e) {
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

  window.addEventListener('beforeunload', (e) => {
    if (version !== savedVersion) { e.preventDefault(); e.returnValue = ''; }
  });

  // ---------- modifiche ----------
  function setMany(slotIds, value) {
    if (!data.votingOpen) return;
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

  /** Seleziona tutto il gruppo se non e' tutto selezionato, altrimenti lo svuota. */
  const toggleGroup = (ids) => setMany(ids, !ids.every((id) => selected.has(id)));

  // ---------- disegno ----------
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
    c.td.style.setProperty('--p', total ? n / total : 0);
    c.btn.textContent = n ? String(n) : '';
    c.btn.setAttribute('aria-label', `${c.day.label} ${c.slot.start}–${c.slot.end}: ${n} su ${total} disponibili`);
  }

  function render() {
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
    renderSide();
  }

  function renderSide() {
    const list = people();
    $('people-count').textContent = list.length;
    $('people').textContent = list.length ? list.map((p) => p.name).join(', ') : 'Ancora nessuno.';
    renderBest(list);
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
      const li = Grid.el('li');
      const n = x.ids.length;
      li.appendChild(Grid.el('strong', null, `${x.day.label}, ${x.slot.start}–${x.slot.end}`));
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
    box.appendChild(Grid.el('h3', null, `${c.day.label}, ${c.slot.start}–${c.slot.end}`));
    box.appendChild(Grid.el('p', 'yes', `✅ Disponibili (${yes.length}): ${yes.join(', ') || 'nessuno'}`));
    box.appendChild(Grid.el('p', 'no', `❌ Non disponibili (${no.length}): ${no.join(', ') || 'nessuno'}`));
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
