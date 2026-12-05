/* Live preview of the slots that will be created (same logic as the server-side SlotGenerator). */
(() => {
  const form = document.getElementById('event-form');
  const out = document.getElementById('preview');
  const vbFields = document.getElementById('volleyball-fields');
  const stepField = document.getElementById('step-field');
  const val = (name) => form.elements[name].value;
  const minutes = (t) => { const [h, m] = t.split(':').map(Number); return h * 60 + m; };
  const fmt = (m) => `${String(Math.floor(m / 60) % 24).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
  const euro = (n) => n.toLocaleString('it-IT', { style: 'currency', currency: 'EUR' });

  function slotText() {
    const start = val('startDate'), end = val('endDate'), ds = val('dayStart'), de = val('dayEnd');
    if (!start || !end || !ds || !de) return 'compila date e orari.';
    const days = new Set([...form.querySelectorAll('input[name="weekdays"]:checked')].map((c) => Number(c.value)));
    const s = minutes(ds), e = de === '00:00' ? 1440 : minutes(de);
    const wholeDay = val('slotMinutes') === '0';
    const dur = wholeDay ? e - s : Number(val('slotMinutes'));
    const step = wholeDay ? dur : Number(val('stepMinutes'));

    const slots = [];
    for (let m = s; dur > 0 && m + dur <= e; m += step) slots.push(`${fmt(m)}–${fmt(m + dur)}`);

    let nDays = 0;
    const d = new Date(start + 'T12:00:00'), last = new Date(end + 'T12:00:00');
    for (; d <= last && nDays < 1000; d.setDate(d.getDate() + 1)) {
      if (days.has(((d.getDay() + 6) % 7) + 1)) nDays++;
    }
    if (!slots.length || !nDays) return 'nessuna fascia: controlla orari, durata e giorni.';
    if (wholeDay) return `${nDays} giorni, una casella per giorno (${slots[0]}).`;
    return `${nDays} giorni × ${slots.length} fasce = ${nDays * slots.length} caselle (${slots.join(', ')})`;
  }

  function costText() {
    const cost = Number(val('courtHourlyCost')), hours = Number(val('courtHours')), people = Number(val('maxPeople'));
    if (!(people > 0)) return '';
    const share = Math.round((cost * hours / people) * 100) / 100;
    return ` Campo ${euro(cost * hours)} ÷ ${people} = ${euro(share)} a testa (tesserati); ` +
      `${euro(share + Number(val('dailyFee')))} con giornaliero; ${euro(share + Number(val('membershipFee')))} per chi si tessera.`;
  }

  function update() {
    const volleyball = form.querySelector('input[name="type"]:checked')?.value === 'VOLLEYBALL';
    vbFields.hidden = !volleyball;
    stepField.hidden = val('slotMinutes') === '0';
    out.textContent = slotText() + (volleyball ? costText() : '');
  }

  form.addEventListener('input', update);
  form.addEventListener('change', update);
  update();
})();
