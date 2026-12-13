const GROUP_LABELS = {
  ALL: 'All',
  COLOUR: 'Colour',
  SLIDE: 'Slide',
  'B&W': 'B&W',
  CINE: 'Cine',
};

const KIND_LABELS = {
  neg: 'Colour negative',
  slide: 'Reversal slide',
  bw: 'Monochrome silver',
  cine: 'Motion picture',
};

const INITIAL_LIMIT = 16;

function parseHexRgb(hex) {
  const clean = String(hex || '#1f2725').replace('#', '');
  const full = clean.length === 3
    ? clean.split('').map((c) => c + c).join('')
    : clean.padEnd(6, '0').slice(0, 6);
  return [
    parseInt(full.slice(0, 2), 16),
    parseInt(full.slice(2, 4), 16),
    parseInt(full.slice(4, 6), 16),
  ];
}

function relativeLuminance(hex) {
  const [r, g, b] = parseHexRgb(hex).map((v) => {
    const c = v / 255;
    return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrastInk(bgHex) {
  return relativeLuminance(bgHex) > 0.36 ? '#141517' : '#f2f0ea';
}

function formatEv(ev) {
  if (!ev) return '0.0 EV';
  return `${ev > 0 ? '+' : ''}${Number(ev).toFixed(1)} EV`;
}

function lutCode(lutFile) {
  const match = String(lutFile || '').match(/(LOOK\d+)/i);
  return match ? match[1].toUpperCase() : 'LUT';
}

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function halationCssColor(tint) {
  if (!Array.isArray(tint) || tint.length < 3) return 'rgb(255, 80, 24)';
  const r = Math.round(Math.min(1, Math.max(0, tint[0])) * 255);
  const g = Math.round(Math.min(1, Math.max(0, tint[1])) * 255);
  const b = Math.round(Math.min(1, Math.max(0, tint[2])) * 255);
  return `rgb(${r}, ${g}, ${b})`;
}

async function initFilmCatalogue() {
  const root = document.getElementById('halide-film-catalogue');
  if (!root) return;

  const filtersEl = root.querySelector('[data-film-filters]');
  const searchEl = root.querySelector('[data-film-search]');
  const sortEl = root.querySelector('[data-film-sort]');
  const countEl = root.querySelector('[data-film-count]');
  const gridEl = root.querySelector('[data-film-grid]');
  const moreWrapEl = root.querySelector('[data-film-more-wrap]');
  const moreBtnEl = root.querySelector('[data-film-more]');
  const dialogEl = document.getElementById('halide-film-dialog');

  let stocks = [];
  let activeGroup = 'ALL';
  let query = '';
  let sortBy = 'catalog';
  let expanded = false;
  let filtered = [];
  let activeModalIndex = -1;

  try {
    const res = await fetch('assets/films/catalog.json', { cache: 'no-cache' });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    stocks = Array.isArray(data.stocks) ? data.stocks : [];
  } catch (err) {
    if (gridEl) {
      gridEl.innerHTML = `<p class="halide-film-empty">Unable to load the 70-stock film catalog right now. Please view this page over HTTP/HTTPS.</p>`;
    }
    return;
  }

  // Build group filter counts
  const counts = {
    ALL: stocks.length,
    COLOUR: stocks.filter((s) => s.group === 'COLOUR').length,
    SLIDE: stocks.filter((s) => s.group === 'SLIDE').length,
    'B&W': stocks.filter((s) => s.group === 'B&W').length,
    CINE: stocks.filter((s) => s.group === 'CINE').length,
  };

  if (filtersEl) {
    filtersEl.innerHTML = Object.keys(GROUP_LABELS)
      .map((key) => {
        const selected = key === activeGroup;
        return `<button type="button" class="halide-film-filter" role="tab" aria-selected="${selected}" data-group="${key}">${GROUP_LABELS[key]} <span class="halide-film-filter__n">${counts[key]}</span></button>`;
      })
      .join('');

    filtersEl.addEventListener('click', (e) => {
      const btn = e.target.closest('[data-group]');
      if (!btn) return;
      activeGroup = btn.getAttribute('data-group') || 'ALL';
      filtersEl.querySelectorAll('[data-group]').forEach((el) => {
        el.setAttribute('aria-selected', String(el === btn));
      });
      render();
    });
  }

  if (searchEl) {
    searchEl.addEventListener('input', () => {
      query = searchEl.value.trim().toLowerCase();
      render();
    });
  }

  if (sortEl) {
    sortEl.addEventListener('change', () => {
      sortBy = sortEl.value;
      render();
    });
  }

  if (moreBtnEl) {
    moreBtnEl.addEventListener('click', () => {
      expanded = !expanded;
      render();
    });
  }

  function applyFilters() {
    const q = query;
    let list = stocks.filter((s) => {
      if (activeGroup !== 'ALL' && s.group !== activeGroup) return false;
      if (!q) return true;
      const hay = `${s.brand} ${s.name} ${s.fullName} ${s.process} ${s.group} ${s.desc} iso ${s.boxIso} ${lutCode(s.lutFile)}`.toLowerCase();
      return hay.includes(q);
    });

    if (sortBy === 'iso-asc') {
      list = [...list].sort((a, b) => (a.boxIso - b.boxIso) || (a.index - b.index));
    } else if (sortBy === 'iso-desc') {
      list = [...list].sort((a, b) => (b.boxIso - a.boxIso) || (a.index - b.index));
    } else if (sortBy === 'brand') {
      list = [...list].sort((a, b) => a.fullName.localeCompare(b.fullName));
    } else if (sortBy === 'grain') {
      list = [...list].sort((a, b) => (b.grain - a.grain) || (a.index - b.index));
    }
    return list;
  }

  function renderCard(stock) {
    const bg = stock.badge?.bg || '#26292c';
    const band = stock.badge?.band || '#9fc7b8';
    const accent = stock.badge?.accent || band;
    const fg = contrastInk(bg);
    const numText = stock.badge?.numText || String(stock.boxIso);
    const code = lutCode(stock.lutFile);

    return `
      <button type="button" class="halide-film-card" data-stock-key="${escapeHtml(stock.key)}" aria-label="Inspect ${escapeHtml(stock.fullName)} (${escapeHtml(stock.process)}, ISO ${stock.boxIso})">
        <div class="halide-film-card__head" style="background:${escapeHtml(bg)};color:${fg};border-bottom-color:${escapeHtml(band)};">
          <span class="halide-film-card__swatch" style="background:${escapeHtml(accent)};" aria-hidden="true"></span>
          <span class="halide-film-card__title">
            <span class="halide-film-card__brand">${escapeHtml(stock.brand)}</span>
            <strong class="halide-film-card__name">${escapeHtml(stock.name)}</strong>
          </span>
          <span class="halide-film-card__iso">${escapeHtml(numText)}</span>
        </div>
        <div class="halide-film-card__media">
          <img src="assets/films/previews/${escapeHtml(stock.key)}.jpg" alt="${escapeHtml(stock.fullName)} film simulation preview" width="512" height="288" loading="lazy" decoding="async" referrerpolicy="no-referrer">
        </div>
        <div class="halide-film-card__body">
          <p class="halide-film-card__desc">${escapeHtml(stock.desc)}</p>
          <p class="halide-film-card__meta">
            <span>${escapeHtml(stock.process)}</span>
            <span aria-hidden="true">&middot;</span>
            <span>ISO ${stock.boxIso}</span>
            <span aria-hidden="true">&middot;</span>
            <span>${stock.balanceKelvin}K</span>
            <span aria-hidden="true">&middot;</span>
            <span>${escapeHtml(code)}</span>
          </p>
        </div>
      </button>
    `;
  }

  function render() {
    filtered = applyFilters();
    const isDefaultView = activeGroup === 'ALL' && !query && sortBy === 'catalog';
    const showAll = expanded || !isDefaultView || filtered.length <= INITIAL_LIMIT;
    const visible = showAll ? filtered : filtered.slice(0, INITIAL_LIMIT);

    if (countEl) {
      countEl.textContent = filtered.length === stocks.length
        ? `${stocks.length} of ${stocks.length} stocks · Select any stock to compare before & after`
        : `${filtered.length} of ${stocks.length} stocks matching filter`;
    }

    if (gridEl) {
      if (visible.length === 0) {
        gridEl.innerHTML = `<p class="halide-film-empty">No film stocks match "${escapeHtml(query)}". Try searching for Kodak, Fuji, Ilford, E-6, 400, or tungsten.</p>`;
      } else {
        gridEl.innerHTML = visible.map(renderCard).join('');
      }
    }

    if (moreWrapEl && moreBtnEl) {
      if (isDefaultView && filtered.length > INITIAL_LIMIT) {
        moreWrapEl.hidden = false;
        moreBtnEl.textContent = expanded
          ? 'Show fewer film stocks'
          : `Show all ${filtered.length} film stocks`;
      } else {
        moreWrapEl.hidden = true;
      }
    }
  }

  // Modal Inspector + Interactive Before/After Comparison Slider
  function openModalForStock(key) {
    if (!dialogEl) return;
    const idx = filtered.findIndex((s) => s.key === key);
    if (idx === -1) return;
    activeModalIndex = idx;
    populateModal(filtered[idx]);
    if (typeof dialogEl.showModal === 'function') {
      if (!dialogEl.open) dialogEl.showModal();
    } else {
      dialogEl.setAttribute('open', '');
    }
  }

  function populateModal(stock) {
    if (!dialogEl || !stock) return;
    const bg = stock.badge?.bg || '#26292c';
    const band = stock.badge?.band || '#9fc7b8';
    const accent = stock.badge?.accent || band;
    const fg = contrastInk(bg);

    const headEl = dialogEl.querySelector('[data-modal-head]');
    if (headEl) {
      headEl.style.background = bg;
      headEl.style.color = fg;
      headEl.style.borderBottomColor = band;
    }
    const swatchEl = dialogEl.querySelector('[data-modal-swatch]');
    if (swatchEl) swatchEl.style.background = accent;

    const brandEl = dialogEl.querySelector('[data-modal-brand]');
    const titleEl = dialogEl.querySelector('[data-modal-title]');
    const descEl = dialogEl.querySelector('[data-modal-desc]');
    const counterEl = dialogEl.querySelector('[data-modal-counter]');
    const afterImg = dialogEl.querySelector('[data-modal-after-img]');
    const afterLbl = dialogEl.querySelector('[data-modal-after-label]');
    const specsEl = dialogEl.querySelector('[data-modal-specs]');
    const rangeEl = dialogEl.querySelector('[data-compare-range]');

    if (brandEl) brandEl.textContent = `${stock.brand} · ${stock.process} · ${lutCode(stock.lutFile)}`;
    if (titleEl) titleEl.textContent = stock.fullName;
    if (descEl) descEl.textContent = stock.desc;
    if (counterEl) counterEl.textContent = `${activeModalIndex + 1} / ${filtered.length}`;
    if (afterImg) {
      afterImg.src = `assets/films/previews/${stock.key}.jpg`;
      afterImg.alt = `${stock.fullName} graded preview`;
    }
    if (afterLbl) afterLbl.textContent = stock.fullName;

    if (rangeEl) {
      rangeEl.value = '56';
      updateCompareSplit(56);
    }

    if (specsEl) {
      const halText = stock.halation > 0
        ? `<span class="halide-hal-dot" style="background:${halationCssColor(stock.halTint)};" aria-hidden="true"></span>${Math.round(stock.halation * 100)}% · Thr ${Number(stock.halThr).toFixed(2)}`
        : 'None';
      const monoText = stock.mono && Array.isArray(stock.monoMix)
        ? `R ${Math.round(stock.monoMix[0] * 100)}% · G ${Math.round(stock.monoMix[1] * 100)}% · B ${Math.round(stock.monoMix[2] * 100)}%`
        : 'Full colour 3D LUT';
      const grainText = `${(stock.grain * 100).toFixed(1)}% density · ${Number(stock.grainSize).toFixed(2)}× size`;

      specsEl.innerHTML = `
        <div><dt>Process</dt><dd>${escapeHtml(stock.process)}</dd></div>
        <div><dt>Emulsion type</dt><dd>${escapeHtml(KIND_LABELS[stock.kind] || stock.group)}</dd></div>
        <div><dt>Box ISO</dt><dd>ISO ${stock.boxIso}</dd></div>
        <div><dt>Color balance</dt><dd>${stock.balanceKelvin}K${stock.balanceKelvin <= 3600 ? ' tungsten' : ' daylight'}</dd></div>
        <div><dt>Exposure shift</dt><dd>${formatEv(stock.ev)}</dd></div>
        <div><dt>Halation</dt><dd>${halText}</dd></div>
        <div><dt>Film grain</dt><dd>${grainText}</dd></div>
        <div><dt>Channel response</dt><dd>${monoText}</dd></div>
        <div><dt>Bundled LUT</dt><dd>${escapeHtml(stock.lutFile)} · 33³ Cineon</dd></div>
        <div><dt>Profile source</dt><dd>${escapeHtml(stock.source || 'halide')}</dd></div>
      `;
    }
  }

  function updateCompareSplit(pct) {
    if (!dialogEl) return;
    const stage = dialogEl.querySelector('[data-compare-stage]');
    if (stage) stage.style.setProperty('--split', `${pct}%`);
  }

  if (gridEl) {
    gridEl.addEventListener('click', (e) => {
      const card = e.target.closest('[data-stock-key]');
      if (!card) return;
      openModalForStock(card.getAttribute('data-stock-key'));
    });
  }

  if (dialogEl) {
    const closeBtn = dialogEl.querySelector('[data-modal-close]');
    const prevBtn = dialogEl.querySelector('[data-modal-prev]');
    const nextBtn = dialogEl.querySelector('[data-modal-next]');
    const rangeEl = dialogEl.querySelector('[data-compare-range]');

    if (closeBtn) closeBtn.addEventListener('click', () => dialogEl.close());
    if (prevBtn) {
      prevBtn.addEventListener('click', () => {
        if (!filtered.length) return;
        activeModalIndex = (activeModalIndex - 1 + filtered.length) % filtered.length;
        populateModal(filtered[activeModalIndex]);
      });
    }
    if (nextBtn) {
      nextBtn.addEventListener('click', () => {
        if (!filtered.length) return;
        activeModalIndex = (activeModalIndex + 1) % filtered.length;
        populateModal(filtered[activeModalIndex]);
      });
    }
    if (rangeEl) {
      rangeEl.addEventListener('input', () => updateCompareSplit(Number(rangeEl.value)));
    }

    // Close on backdrop click
    dialogEl.addEventListener('click', (e) => {
      if (e.target === dialogEl) dialogEl.close();
    });

    // Keyboard navigation when modal is open
    dialogEl.addEventListener('keydown', (e) => {
      if (!dialogEl.open || !filtered.length) return;
      if (e.target && e.target.matches && e.target.matches('input[type="range"]')) return;
      if (e.key === 'ArrowLeft') {
        e.preventDefault();
        activeModalIndex = (activeModalIndex - 1 + filtered.length) % filtered.length;
        populateModal(filtered[activeModalIndex]);
      } else if (e.key === 'ArrowRight') {
        e.preventDefault();
        activeModalIndex = (activeModalIndex + 1) % filtered.length;
        populateModal(filtered[activeModalIndex]);
      }
    });
  }

  render();
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', initFilmCatalogue);
} else {
  initFilmCatalogue();
}
