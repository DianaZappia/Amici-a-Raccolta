/*
 * Days x times grid, used by both the event page and the admin management page.
 *
 * Grid.build(table, data, opts) draws the table. opts:
 *   paint(cell)              -> updates how a cell looks (cell = {td, btn, slot, day})
 *   onCell(cell)             -> click/tap on a cell
 *   onRow(day) / onCol(time) -> click on a row / column header (optional)
 *   dragValue(cell)          -> if present, enables mouse dragging: value to apply
 *   onDrag(cell, value)      -> applies the value to a cell while dragging
 * Returns { cells: Map<slotId, cell>, repaint() }.
 */
window.Grid = (() => {
  function el(tag, cls, text) {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }

  function bindOnce(table) {
    if (table._bound) return;
    table._bound = true;
    let painting = false, value = null, suppressClick = false;
    const cellOf = (e) => {
      const td = e.target.closest && e.target.closest('td.cell');
      return td && table._grid.cells.get(Number(td.dataset.slotId));
    };

    table.addEventListener('pointerdown', (e) => {
      const o = table._grid.opts;
      if (e.pointerType !== 'mouse' || e.button !== 0 || !o.dragValue) return;
      const c = cellOf(e);
      if (!c) return;
      e.preventDefault();
      painting = true;
      suppressClick = true;
      value = o.dragValue(c);
      o.onDrag(c, value);
    });
    table.addEventListener('pointerover', (e) => {
      if (!painting) return;
      const c = cellOf(e);
      if (c) table._grid.opts.onDrag(c, value);
    });
    window.addEventListener('pointerup', () => { painting = false; });

    table.addEventListener('click', (e) => {
      const o = table._grid.opts;
      const head = e.target.closest('button[data-row], button[data-col]');
      if (head) {
        if (head.dataset.row && o.onRow) o.onRow(table._grid.days.find((d) => d.date === head.dataset.row));
        if (head.dataset.col && o.onCol) o.onCol(head.dataset.col);
        return;
      }
      if (suppressClick) { suppressClick = false; return; }
      const c = cellOf(e);
      if (c && o.onCell) o.onCell(c);
    });
  }

  function build(table, data, opts) {
    table.innerHTML = '';
    const cells = new Map();

    const headRow = table.createTHead().insertRow();
    headRow.appendChild(el('th', 'corner'));
    // A single column (one slot per day): show the whole time window as header.
    const first = data.days[0] && data.days[0].slots[0];
    const colLabel = (t) => (data.times.length === 1 && first ? `${first.start}–${first.end}` : t);
    for (const t of data.times) {
      const th = el('th', 'col-head');
      th.scope = 'col';
      if (opts.onCol) {
        const b = el('button', 'head-btn', colLabel(t));
        b.type = 'button';
        b.dataset.col = t;
        b.title = 'Seleziona/deseleziona tutta la colonna';
        th.appendChild(b);
      } else th.textContent = colLabel(t);
      headRow.appendChild(th);
    }

    const body = table.createTBody();
    for (const day of data.days) {
      const tr = body.insertRow();
      if (day.weekend) tr.className = 'weekend';
      const th = el('th', 'row-head');
      th.scope = 'row';
      if (opts.onRow) {
        const b = el('button', 'head-btn', day.label);
        b.type = 'button';
        b.dataset.row = day.date;
        b.title = 'Seleziona/deseleziona tutto il giorno';
        th.appendChild(b);
      } else th.textContent = day.label;
      tr.appendChild(th);

      const byStart = new Map(day.slots.map((s) => [s.start, s]));
      for (const t of data.times) {
        const td = tr.insertCell();
        const slot = byStart.get(t);
        if (!slot) { td.className = 'none'; continue; }
        td.className = 'cell';
        td.dataset.slotId = slot.id;
        const btn = el('button', 'cell-btn');
        btn.type = 'button';
        btn.setAttribute('aria-label', `${day.label} ${slot.start}–${slot.end}`);
        td.appendChild(btn);
        const cell = { td, btn, slot, day };
        cells.set(slot.id, cell);
      }
    }

    const grid = {
      cells,
      opts,
      days: data.days,
      repaint() { for (const c of cells.values()) opts.paint(c); },
    };
    table._grid = grid;
    bindOnce(table);
    grid.repaint();
    return grid;
  }

  return { build, el };
})();
