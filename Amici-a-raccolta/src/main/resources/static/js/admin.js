/* Gestione admin: attiva/disattiva singole fasce orarie. */
(() => {
  const app = document.getElementById('admin-app');
  const eventId = app.dataset.eventId;
  const table = document.getElementById('grid');
  const status = document.getElementById('save-status');

  document.getElementById('copy-btn').addEventListener('click', async (e) => {
    const input = document.getElementById('share-url');
    try { await navigator.clipboard.writeText(input.value); } catch { input.select(); document.execCommand('copy'); }
    e.target.textContent = 'Copiato ✓';
    setTimeout(() => { e.target.textContent = 'Copia'; }, 2000);
  });

  let pending = 0;
  async function setActive(cells, active) {
    const todo = cells.filter((c) => c.slot.active !== active);
    if (!todo.length) return;
    todo.forEach((c) => { c.slot.active = active; paint(c); });
    pending++;
    status.textContent = 'Salvataggio…';
    status.dataset.kind = 'pending';
    try {
      for (const c of todo) {
        const res = await fetch(`/api/admin/events/${eventId}/slots/${c.slot.id}`, {
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ active }),
        });
        if (!res.ok) throw new Error(res.status);
      }
      if (--pending === 0) { status.textContent = 'Salvato ✓'; status.dataset.kind = 'ok'; }
    } catch {
      pending--;
      todo.forEach((c) => { c.slot.active = !active; paint(c); });
      status.textContent = 'Errore nel salvataggio, riprova.';
      status.dataset.kind = 'error';
    }
  }

  function paint(c) {
    c.td.classList.toggle('off', !c.slot.active);
    c.btn.textContent = c.slot.active ? `${c.slot.start}` : '—';
    c.btn.setAttribute('aria-pressed', c.slot.active);
  }

  const toggleGroup = (cells) => setActive(cells, !cells.every((c) => c.slot.active));

  fetch(`/api/admin/events/${eventId}`)
    .then((r) => r.json())
    .then((data) => {
      const grid = Grid.build(table, data, {
        paint,
        onCell: (c) => setActive([c], !c.slot.active),
        onRow: (day) => toggleGroup([...grid.cells.values()].filter((c) => c.day.date === day.date)),
        onCol: (t) => toggleGroup([...grid.cells.values()].filter((c) => c.slot.start === t)),
      });
    });
})();
