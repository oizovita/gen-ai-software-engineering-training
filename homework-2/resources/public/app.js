'use strict';

// Enum values mirror support.model; ticket data always comes from the API.
const ENUMS = {
  category: ['account_access', 'technical_issue', 'billing_question', 'feature_request', 'bug_report', 'other'],
  priority: ['urgent', 'high', 'medium', 'low'],
  status: ['new', 'in_progress', 'waiting_customer', 'resolved', 'closed'],
  'metadata.source': ['web_form', 'email', 'api', 'chat', 'phone'],
  'metadata.device_type': ['desktop', 'mobile', 'tablet'],
};
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

const $ = (sel, root = document) => root.querySelector(sel);
const label = (v) => (v || '').replace(/_/g, ' ');
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const fmtDate = (iso) => (iso ? new Date(iso).toLocaleString() : '—');

let current = null; // ticket shown in the detail drawer
let editing = null; // ticket being edited, null when creating

// ---------------------------------------------------------------------------
// API

async function api(method, path, body) {
  const opts = { method, headers: {} };
  if (body instanceof FormData) opts.body = body;
  else if (body !== undefined) {
    opts.headers['Content-Type'] = 'application/json';
    opts.body = JSON.stringify(body);
  }
  let res;
  try {
    res = await fetch(path, opts);
  } catch {
    throw new Error('Cannot reach the server. Is the API running?');
  }
  const data = res.status === 204 ? null : await res.json().catch(() => null);
  if (!res.ok) {
    const err = new Error(data?.message || `Request failed (${res.status})`);
    err.status = res.status;
    err.data = data;
    throw err;
  }
  return data;
}

// ---------------------------------------------------------------------------
// Feedback

function toast(message, kind = 'ok') {
  const el = document.createElement('div');
  el.className = `toast ${kind === 'error' ? 'error' : ''}`;
  el.textContent = message;
  $('#toasts').append(el);
  setTimeout(() => el.remove(), kind === 'error' ? 6000 : 3000);
}

// ---------------------------------------------------------------------------
// List

function fillSelect(select, values, keepFirst = true) {
  if (!keepFirst) select.innerHTML = '';
  for (const v of values) select.append(new Option(label(v), v));
}

function filterParams() {
  const params = new URLSearchParams();
  for (const [k, v] of new FormData($('#filters'))) if (v) params.set(k, v);
  return params;
}

async function loadTickets() {
  try {
    const { count, tickets } = await api('GET', `/tickets?${filterParams()}`);
    $('#count').textContent = `${count} ticket${count === 1 ? '' : 's'}`;
    $('#empty').hidden = count > 0;
    $('#rows').innerHTML = tickets.map((t) => `
      <tr data-id="${esc(t.id)}">
        <td class="subject">${esc(t.subject)}</td>
        <td class="hide-mobile">${esc(t.customer_name)}<br><small class="muted">${esc(t.customer_email)}</small></td>
        <td>${esc(label(t.category))}</td>
        <td><span class="badge ${esc(t.priority)}">${esc(t.priority)}</span></td>
        <td>${esc(label(t.status))}</td>
        <td class="hide-mobile">${esc(fmtDate(t.created_at))}</td>
      </tr>`).join('');
  } catch (e) {
    toast(e.message, 'error');
  }
}

// ---------------------------------------------------------------------------
// Details

function renderDetail(t) {
  current = t;
  $('#d-subject').textContent = t.subject;
  const c = t.classification;
  const md = t.metadata || {};
  $('#d-body').innerHTML = `
    <dl class="props">
      <dt>Status</dt><dd>${esc(label(t.status))}</dd>
      <dt>Category</dt><dd>${esc(label(t.category))}</dd>
      <dt>Priority</dt><dd><span class="badge ${esc(t.priority)}">${esc(t.priority)}</span></dd>
      <dt>Customer</dt><dd>${esc(t.customer_name)} · ${esc(t.customer_email)} · ${esc(t.customer_id)}</dd>
      <dt>Assigned to</dt><dd>${esc(t.assigned_to || '—')}</dd>
      <dt>Tags</dt><dd>${(t.tags || []).map((x) => `<span class="badge">${esc(x)}</span>`).join(' ') || '—'}</dd>
      <dt>Created</dt><dd>${esc(fmtDate(t.created_at))}</dd>
      <dt>Updated</dt><dd>${esc(fmtDate(t.updated_at))}</dd>
      <dt>Resolved</dt><dd>${esc(fmtDate(t.resolved_at))}</dd>
    </dl>
    <p class="description">${esc(t.description)}</p>
    <section class="box">
      <h3>Classification</h3>
      ${c ? `
        <div>${esc(label(c.category))} · ${esc(c.priority)} ${c.manual_override ? '<span class="badge">manual override</span>' : ''}</div>
        <small class="muted">Confidence ${Math.round(c.confidence * 100)}%</small>
        <div class="meter"><span style="width:${Math.round(c.confidence * 100)}%"></span></div>
        <p>${esc(c.reasoning)}</p>
        <div class="keywords">${(c.keywords || []).map((k) => `<span class="badge">${esc(k)}</span>`).join('')}</div>`
      : '<p class="muted">Not classified yet. Use “Auto-classify”.</p>'}
    </section>
    <section class="box">
      <h3>Metadata</h3>
      <dl class="props">
        <dt>Source</dt><dd>${esc(md.source || '—')}</dd>
        <dt>Browser</dt><dd>${esc(md.browser || '—')}</dd>
        <dt>Device</dt><dd>${esc(md.device_type || '—')}</dd>
      </dl>
    </section>
    <section class="box">
      <h3>Decision log</h3>
      <ol class="log" id="d-log"><li class="muted">Loading…</li></ol>
    </section>`;
  loadLog(t.id);
}

async function loadLog(id) {
  try {
    const { entries } = await api('GET', `/tickets/${encodeURIComponent(id)}/classification-log`);
    const el = $('#d-log');
    if (!el || current?.id !== id) return;
    el.innerHTML = entries.length
      ? entries.map((e) => `<li>${esc(fmtDate(e.at))} — <b>${esc(e.type)}</b>: ${esc(label(e.category))} / ${esc(e.priority)} (${Math.round(e.confidence * 100)}%)</li>`).join('')
      : '<li class="muted">No decisions yet.</li>';
  } catch (e) {
    toast(e.message, 'error');
  }
}

async function openDetail(id) {
  try {
    renderDetail(await api('GET', `/tickets/${encodeURIComponent(id)}`));
    $('#detail').showModal();
  } catch (e) {
    toast(e.message, 'error');
  }
}

async function classifyCurrent(force = false) {
  const btn = $('#d-classify');
  btn.disabled = true;
  try {
    const res = await api('POST', `/tickets/${encodeURIComponent(current.id)}/auto-classify${force ? '?force=true' : ''}`);
    renderDetail(res.ticket);
    toast(`Classified as ${label(res.category)} / ${res.priority} (${Math.round(res.confidence * 100)}% confidence)`);
    loadTickets();
  } catch (e) {
    if (e.status === 409 && confirm('This ticket was classified manually. Overwrite with the automatic result?')) {
      return classifyCurrent(true);
    }
    toast(e.message, 'error');
  } finally {
    btn.disabled = false;
  }
}

async function deleteCurrent() {
  if (!confirm(`Delete “${current.subject}”?`)) return;
  try {
    await api('DELETE', `/tickets/${encodeURIComponent(current.id)}`);
    $('#detail').close();
    toast('Ticket deleted');
    loadTickets();
  } catch (e) {
    toast(e.message, 'error');
  }
}

// ---------------------------------------------------------------------------
// Create / edit form

function openForm(ticket = null) {
  editing = ticket;
  const form = $('#ticket-form');
  form.reset();
  clearErrors(form);
  $('#form-title').textContent = ticket ? 'Edit ticket' : 'New ticket';
  $('#auto-row').hidden = !!ticket;
  if (ticket) {
    for (const el of form.elements) {
      if (!el.name || el.type === 'checkbox') continue;
      const [a, b] = el.name.split('.');
      const v = b ? ticket[a]?.[b] : ticket[a];
      el.value = Array.isArray(v) ? v.join(', ') : (v ?? '');
    }
  } else {
    form.elements.category.value = 'other';
    form.elements.priority.value = 'medium';
    form.elements.status.value = 'new';
  }
  $('#form-dialog').showModal();
}

function clearErrors(form) {
  form.querySelectorAll('.field-error').forEach((e) => e.remove());
  form.querySelectorAll('[aria-invalid]').forEach((e) => e.removeAttribute('aria-invalid'));
}

function showError(form, field, message) {
  const el = form.elements[field];
  if (!el) return toast(`${field}: ${message}`, 'error');
  el.setAttribute('aria-invalid', 'true');
  const msg = document.createElement('span');
  msg.className = 'field-error';
  msg.textContent = message;
  el.closest('label').append(msg);
}

// Client-side mirror of the server rules; the server stays the authority.
function validate(form) {
  const v = (n) => form.elements[n].value.trim();
  const errors = [];
  for (const f of ['customer_id', 'customer_name']) if (!v(f)) errors.push([f, 'is required']);
  if (!EMAIL_RE.test(v('customer_email'))) errors.push(['customer_email', 'must be a valid email address']);
  if (v('subject').length < 1 || v('subject').length > 200) errors.push(['subject', 'must be 1-200 characters']);
  if (v('description').length < 10 || v('description').length > 2000) errors.push(['description', 'must be 10-2000 characters']);
  return errors;
}

function formPayload(form) {
  const payload = { metadata: {} };
  for (const el of form.elements) {
    if (!el.name || el.type === 'checkbox' || el.type === 'submit' || el.type === 'button') continue;
    const value = el.value.trim();
    const [a, b] = el.name.split('.');
    if (b) { if (value) payload.metadata[b] = value; continue; }
    if (a === 'tags') payload.tags = value ? value.split(',').map((x) => x.trim()).filter(Boolean) : [];
    else if (a === 'assigned_to') payload.assigned_to = value || null;
    else payload[a] = value;
  }
  return payload;
}

async function submitForm(event) {
  event.preventDefault();
  const form = event.target;
  clearErrors(form);
  const errors = validate(form);
  if (errors.length) {
    errors.forEach(([f, m]) => showError(form, f, m));
    return;
  }
  const payload = formPayload(form);
  const submit = form.querySelector('[type=submit]');
  submit.disabled = true;
  try {
    let ticket;
    if (editing) {
      ticket = await api('PUT', `/tickets/${encodeURIComponent(editing.id)}`, payload);
      toast('Ticket updated');
    } else {
      const auto = form.elements.auto_classify.checked ? '?auto_classify=true' : '';
      ticket = await api('POST', `/tickets${auto}`, payload);
      toast('Ticket created');
    }
    $('#form-dialog').close();
    loadTickets();
    if ($('#detail').open || editing) { renderDetail(ticket); if (!$('#detail').open) $('#detail').showModal(); }
  } catch (e) {
    if (e.data?.details) e.data.details.forEach((d) => showError(form, d.field, d.message));
    toast(e.message, 'error');
  } finally {
    submit.disabled = false;
  }
}

// ---------------------------------------------------------------------------
// Import

async function submitImport(event) {
  event.preventDefault();
  const form = event.target;
  const file = form.elements.file.files[0];
  if (!file) return toast('Choose a file first', 'error');
  const data = new FormData();
  data.append('file', file);
  if (form.elements.auto_classify.checked) data.append('auto_classify', 'true');
  const submit = form.querySelector('[type=submit]');
  submit.disabled = true;
  $('#import-result').innerHTML = '<p class="muted">Uploading…</p>';
  try {
    const r = await api('POST', '/tickets/import', data);
    $('#import-result').innerHTML = `
      <div class="summary">
        <div><b>${r.total}</b>total</div>
        <div><b>${r.successful}</b>imported</div>
        <div><b>${r.failed}</b>failed</div>
      </div>
      ${r.errors.length ? `<table class="errors"><tbody>${r.errors.map((e) => `
        <tr><td>#${esc(e.record)}${e.line ? ` (line ${esc(e.line)})` : ''}</td>
            <td>${e.errors.map((x) => `${esc(x.field)}: ${esc(x.message)}`).join('<br>')}</td></tr>`).join('')}
      </tbody></table>` : ''}`;
    toast(`Imported ${r.successful} of ${r.total} tickets`, r.failed && !r.successful ? 'error' : 'ok');
    loadTickets();
  } catch (e) {
    $('#import-result').innerHTML = `<p class="field-error">${esc(e.message)}</p>`;
    toast(e.message, 'error');
  } finally {
    submit.disabled = false;
  }
}

// ---------------------------------------------------------------------------
// Wiring

function init() {
  for (const name of ['category', 'priority', 'status']) {
    fillSelect($(`#filters [name=${name}]`), ENUMS[name]);
    fillSelect($(`#ticket-form [name=${name}]`), ENUMS[name], false);
  }
  fillSelect($('#ticket-form [name="metadata.source"]'), ENUMS['metadata.source']);
  fillSelect($('#ticket-form [name="metadata.device_type"]'), ENUMS['metadata.device_type']);

  let timer;
  $('#filters').addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(loadTickets, 250); });
  $('#filters').addEventListener('reset', () => setTimeout(loadTickets));
  $('#filters').addEventListener('submit', (e) => e.preventDefault());

  $('#rows').addEventListener('click', (e) => {
    const row = e.target.closest('tr[data-id]');
    if (row) openDetail(row.dataset.id);
  });

  document.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', () => b.closest('dialog').close()));
  $('#btn-new').addEventListener('click', () => openForm());
  $('#btn-import').addEventListener('click', () => { $('#import-form').reset(); $('#import-result').innerHTML = ''; $('#import-dialog').showModal(); });
  $('#d-edit').addEventListener('click', () => openForm(current));
  $('#d-classify').addEventListener('click', () => classifyCurrent());
  $('#d-delete').addEventListener('click', deleteCurrent);
  $('#ticket-form').addEventListener('submit', submitForm);
  $('#import-form').addEventListener('submit', submitImport);

  loadTickets();
}

init();
