/* Live preview of the slots that will be created (same logic as the server-side SlotGenerator). */
(() => {
  const form = document.getElementById('event-form');
  const out = document.getElementById('preview');
  const val = (name) => form.elements[name].value;
  const minutes = (t) => { const [h, m] = t.split(':').map(Number); return h * 60 + m; };
  const fmt = (m) => `${String(Math.floor(m / 60) % 24).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;

  function update() {
    const start = val('startDate'), end = val('endDate'), ds = val('dayStart'), de = val('dayEnd');
    if (!start || !end || !ds || !de) { out.textContent = 'compila date e orari.'; return; }
    const days = new Set([...form.querySelectorAll('input[name="weekdays"]:checked')].map((c) => Number(c.value)));
    const dur = Number(val('slotMinutes')), step = Number(val('stepMinutes'));
    const s = minutes(ds), e = de === '00:00' ? 1440 : minutes(de);

    const slots = [];
    for (let m = s; m + dur <= e; m += step) slots.push(`${fmt(m)}–${fmt(m + dur)}`);

    let nDays = 0;
    const d = new Date(start + 'T12:00:00'), last = new Date(end + 'T12:00:00');
    for (; d <= last && nDays < 1000; d.setDate(d.getDate() + 1)) {
      if (days.has(((d.getDay() + 6) % 7) + 1)) nDays++;
    }
    if (!slots.length || !nDays) { out.textContent = 'nessuna fascia: controlla orari, durata e giorni.'; return; }
    out.textContent = `${nDays} giorni × ${slots.length} fasce = ${nDays * slots.length} caselle (${slots.join(', ')})`;
  }

  form.addEventListener('input', update);
  form.addEventListener('change', update);
  update();
})();
