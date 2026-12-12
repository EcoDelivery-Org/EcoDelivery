// API base: same origin, or localhost:8080 when opened via file://
const API_BASE = window.location.protocol === 'file:'
  ? 'http://localhost:8080/api'
  : `${window.location.origin}/api`;

const SESSION_KEY = 'ecodelivery.session';
const REFRESH_MS = 15000;
const TELEMETRY_REFRESH_MS = 10000;
const DASHBOARD_REFRESH_MS = 10000;

const state = {
  hubs: [], bikes: [], logs: [], reservations: [],
  tickets: [], couriers: [], companies: [], history: null, bookableBikes: [],
  users: [], technicians: [], courierPolicy: null, clientCouriers: []
};

// ================= Session & roles (US14) =================
// session: { mode: 'auth' | 'demo', token, expiresAt, email, role, courierId, companyId, technician }
let session = null;
// whether the backend has accounts enabled; null until /auth/mode answers
let securityEnabled = null;

const ROLE_LABEL = {
  ADMIN: 'Administrador', OPERATOR: 'Operador de frota', TECHNICIAN: 'Técnico de manutenção',
  COMPANY_MANAGER: 'Gestor de empresa', COURIER: 'Estafeta'
};

// First view after login
const ROLE_HOME = {
  ADMIN: 'overview', OPERATOR: 'overview', TECHNICIAN: 'technician',
  COMPANY_MANAGER: 'client', COURIER: 'courier'
};

// Which data each role loads; it mirrors the API access rules, so no role asks for what it cannot read
const ROLE_DATA = {
  hubs: ['ADMIN', 'OPERATOR', 'COURIER', 'TECHNICIAN'],
  bikes: ['ADMIN', 'OPERATOR', 'COURIER', 'TECHNICIAN'],
  logs: ['ADMIN', 'OPERATOR'],
  reservations: ['ADMIN', 'COURIER'],
  tickets: ['ADMIN', 'OPERATOR', 'TECHNICIAN'],
  couriers: ['ADMIN'],
  companies: ['ADMIN'],
  history: ['ADMIN', 'COURIER', 'COMPANY_MANAGER'],
  dashboard: ['ADMIN', 'OPERATOR'],
  users: ['ADMIN'],
  technicians: ['ADMIN', 'OPERATOR'],
  courierPolicy: ['COURIER']
};

const can = (data) => !!session && ROLE_DATA[data].includes(session.role);
const hasRole = (role) => session?.role === role;
const isCourier = () => hasRole('COURIER');

let refreshTimer = null;
let countdownTimer = null;
let telemetryTimer = null;
let telemetryLoading = false;
let dashboardTimer = null;
let dashboardLoading = false;

const $ = (id) => document.getElementById(id);

const BIKE_STATUS = {
  AVAILABLE:   { label: 'Disponível', cls: 'badge-success' },
  RESERVED:    { label: 'Reservada',  cls: 'badge-warning' },
  IN_USE:      { label: 'Em uso',     cls: 'badge-info' },
  MAINTENANCE: { label: 'Manutenção', cls: 'badge-danger' },
  RETIRED:     { label: 'Retirada',   cls: '' }
};

const RESERVATION_STATUS = {
  RESERVED:  { label: 'Reservada', cls: 'badge-warning' },
  IN_USE:    { label: 'Em uso',    cls: 'badge-info' },
  COMPLETED: { label: 'Concluída', cls: 'badge-success' },
  CANCELLED: { label: 'Cancelada', cls: '' },
  EXPIRED:   { label: 'Expirada',  cls: 'badge-danger' }
};

const TICKET_STATUS = {
  OPEN:     { label: 'Aberto',    cls: 'badge-warning' },
  ASSIGNED: { label: 'Atribuído', cls: 'badge-info' },
  IN_PROGRESS: { label: 'Em curso', cls: 'badge-info' },
  CLOSED:   { label: 'Fechado',   cls: 'badge-success' }
};

const TICKET_PRIORITY = {
  LOW:    { label: 'Baixa', cls: '' },
  MEDIUM: { label: 'Média', cls: 'badge-warning' },
  HIGH:   { label: 'Alta',  cls: 'badge-danger' }
};

const PAYMENT_TYPE = { DEPOSIT: 'Caução', OVERTIME: 'Penalização', REFUND: 'Reembolso', USAGE: 'Taxa de utilização' };

const PAYMENT_STATUS = {
  PENDING:   { label: 'Pendente', cls: 'badge-warning' },
  SUCCEEDED: { label: 'Concluído', cls: 'badge-success' },
  FAILED:    { label: 'Falhou', cls: 'badge-danger' }
};

// ================= Bootstrapping & auth =================
document.addEventListener('DOMContentLoaded', async () => {
  $('loginForm').addEventListener('submit', onLogin);
  $('demoForm').addEventListener('submit', onDemoLogin);
  $('demoRole').addEventListener('change', renderDemoFields);
  $('logoutBtn').addEventListener('click', () => logout());

  await detectAuthMode();
  const saved = readSession();
  if (saved) {
    session = saved;
    enterApp();
  }
});

// US14: with accounts enabled the user logs in; without them (default config) a demo mode lets
// the user pick a role, so each role's web app can still be tried.
async function detectAuthMode() {
  try {
    securityEnabled = (await api('/auth/mode')).securityEnabled;
  } catch {
    securityEnabled = null;
  }
  $('loginForm').classList.toggle('hidden', securityEnabled !== true);
  $('demoForm').classList.toggle('hidden', securityEnabled !== false);
  if (securityEnabled === true) {
    $('loginNote').textContent = 'Use a conta criada pelo administrador da plataforma.';
  } else if (securityEnabled === false) {
    $('loginNote').textContent = 'Modo de demonstração: a autenticação está desligada no servidor. '
      + 'Escolha o papel com que quer entrar.';
    await loadDemoChoices();
  } else {
    $('loginNote').textContent = 'Não foi possível contactar o servidor. Recarregue a página para tentar de novo.';
  }
}

// A stored session is kept only while it matches the server's mode and its token is still valid
function readSession() {
  try {
    const saved = JSON.parse(sessionStorage.getItem(SESSION_KEY));
    if (!saved || !ROLE_LABEL[saved.role]) return null;
    if (saved.mode === 'auth' && (securityEnabled !== true || new Date(saved.expiresAt) <= new Date())) return null;
    if (saved.mode === 'demo' && securityEnabled !== false) return null;
    return saved;
  } catch {
    return null;
  }
}

async function onLogin(e) {
  e.preventDefault();
  const btn = e.target.querySelector('button[type="submit"]');
  btn.disabled = true;
  $('loginError').classList.add('hidden');
  try {
    const data = await api('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email: $('loginEmail').value.trim(), password: $('loginPassword').value })
    });
    session = {
      mode: 'auth', token: data.accessToken, expiresAt: data.expiresAt, email: data.email,
      role: data.role, courierId: data.courierId, companyId: data.companyId
    };
    sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
    $('loginForm').reset();
    enterApp();
  } catch (err) {
    $('loginError').textContent = err.status === 401 ? 'Email ou palavra-passe incorretos.' : err.message;
    $('loginError').classList.remove('hidden');
  } finally {
    btn.disabled = false;
  }
}

async function loadDemoChoices() {
  const [couriers, companies] = await Promise.allSettled([api('/couriers'), api('/companies')]);
  const courierList = couriers.status === 'fulfilled' ? couriers.value : [];
  const companyList = companies.status === 'fulfilled' ? companies.value : [];
  $('demoCourier').innerHTML = courierList.map(c => `<option value="${c.id}">${esc(c.name)}</option>`).join('')
    || '<option value="">Sem estafetas registados</option>';
  $('demoCompany').innerHTML = companyList.map(c => `<option value="${c.id}">${esc(c.name)}</option>`).join('')
    || '<option value="">Sem empresas registadas</option>';
  renderDemoFields();
}

function renderDemoFields() {
  const role = $('demoRole').value;
  $('demoCourierField').classList.toggle('hidden', role !== 'COURIER');
  $('demoCompanyField').classList.toggle('hidden', role !== 'COMPANY_MANAGER');
  $('demoTechnicianField').classList.toggle('hidden', role !== 'TECHNICIAN');
}

function onDemoLogin(e) {
  e.preventDefault();
  const role = $('demoRole').value;
  const demo = { mode: 'demo', role, email: `Demonstração · ${ROLE_LABEL[role]}` };
  if (role === 'COURIER') {
    demo.courierId = integerOrNull($('demoCourier').value);
    if (demo.courierId == null) return toast('Registe primeiro um estafeta.', 'error');
    demo.email = `Demonstração · ${$('demoCourier').selectedOptions[0].textContent}`;
  } else if (role === 'COMPANY_MANAGER') {
    demo.companyId = integerOrNull($('demoCompany').value);
    if (demo.companyId == null) return toast('Registe primeiro uma empresa.', 'error');
    demo.email = `Demonstração · ${$('demoCompany').selectedOptions[0].textContent}`;
  } else if (role === 'TECHNICIAN') {
    demo.technician = $('demoTechnician').value.trim();
    if (!demo.technician) return toast('Indique o nome do técnico.', 'error');
    demo.email = `Demonstração · ${demo.technician}`;
  }
  session = demo;
  sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
  enterApp();
}

function logout(message) {
  session = null;
  sessionStorage.removeItem(SESSION_KEY);
  [refreshTimer, dashboardTimer, telemetryTimer, countdownTimer].forEach(clearInterval);
  refreshTimer = dashboardTimer = telemetryTimer = countdownTimer = null;
  Object.assign(state, {
    hubs: [], bikes: [], logs: [], reservations: [], tickets: [], couriers: [], companies: [],
    history: null, bookableBikes: [], users: [], technicians: [], courierPolicy: null, clientCouriers: []
  });
  $('appView').classList.add('hidden');
  $('loginView').classList.remove('hidden');
  history.replaceState(null, '', location.pathname);
  if (message) toast(message, 'error');
  if (securityEnabled === false) loadDemoChoices();
}

let appInitialised = false;
function enterApp() {
  clearInterval(refreshTimer);
  $('userEmail').textContent = session.email;
  $('userRole').textContent = ROLE_LABEL[session.role];
  $('loginView').classList.add('hidden');
  $('appView').classList.remove('hidden');

  if (!appInitialised) {
    setupNavigation();
    setupForms();
    setupTableActions();
    setupTechnician();
    setupCourier();
    setupUsers();
    initHubMap();
    appInitialised = true;
  }
  applyRole();

  showView(location.hash.replace('#', ''));
  refreshAll();
  clearInterval(refreshTimer);
  clearInterval(dashboardTimer);
  refreshTimer = setInterval(() => {
    if (!$('view-overview').classList.contains('active') && !document.hidden) refreshAll();
  }, REFRESH_MS);
  dashboardTimer = setInterval(() => {
    if ($('view-overview').classList.contains('active') && !document.hidden) refreshDashboard();
  }, DASHBOARD_REFRESH_MS);
}

// Shows only the menus of the session's role and adapts the shared views to it
function applyRole() {
  const role = session.role;
  document.querySelectorAll('.nav-item').forEach(item => {
    item.classList.toggle('hidden', !item.dataset.roles.split(' ').includes(role));
  });
  document.querySelectorAll('.nav-group').forEach(group => {
    group.classList.toggle('hidden', !group.querySelector('.nav-item:not(.hidden)'));
  });
  // a courier, technician or company manager acts only as themselves
  $('paymentCourierId').classList.toggle('hidden', isCourier());
  $('technicianNameField').classList.toggle('hidden', hasRole('TECHNICIAN'));
  $('kpiCompany').classList.toggle('hidden', hasRole('COMPANY_MANAGER'));
  $('finderPolicyNote').classList.toggle('hidden', !isCourier());
  const accounts = session.mode === 'auth';
  $('usersDisabledNote').classList.toggle('hidden', accounts);
  $('usersCard').classList.toggle('hidden', !accounts);
  $('newUserBtn').classList.toggle('hidden', !accounts);
  if (!accounts) $('userFormCard').classList.add('hidden');
}

const canSeeView = (name) => !!document.querySelector(`.nav-item[data-view="${name}"]:not(.hidden)`);

// ================= Navigation =================
function setupNavigation() {
  document.querySelectorAll('.nav-item').forEach(btn =>
    btn.addEventListener('click', () => showView(btn.dataset.view)));

  document.querySelectorAll('[data-toggle]').forEach(btn =>
    btn.addEventListener('click', () => $(btn.dataset.toggle).classList.toggle('hidden')));

  document.querySelectorAll('[data-action="refresh"]').forEach(btn =>
    btn.addEventListener('click', () => { refreshAll(); if ($('view-overview').classList.contains('active')) refreshDashboard(); }));

  // also covers links rendered later (e.g. in the courier's current-session card)
  document.addEventListener('click', (e) => {
    const link = e.target.closest('[data-view-link]');
    if (link) showView(link.dataset.viewLink);
  });

  window.addEventListener('hashchange', () => {
    if (session) showView(location.hash.replace('#', ''));
  });
}

function showView(name) {
  if (!session) return;
  // a view outside the role (typed URL, old bookmark) falls back to the role's home
  if (!$(`view-${name}`) || !canSeeView(name)) name = ROLE_HOME[session.role];
  const wasOverview = $('view-overview').classList.contains('active');
  document.querySelectorAll('.view').forEach(v => v.classList.toggle('active', v.id === `view-${name}`));
  document.querySelectorAll('.nav-item').forEach(n => n.classList.toggle('active', n.dataset.view === name));
  if (location.hash !== `#${name}`) location.hash = name;
  clearInterval(telemetryTimer);
  telemetryTimer = null;
  if (name === 'overview' && !$('appView').classList.contains('hidden')) {
    loadTelemetryAlerts();
    telemetryTimer = setInterval(loadTelemetryAlerts, TELEMETRY_REFRESH_MS);
  }
  if (name === 'overview' && !wasOverview) refreshDashboard();
  if (name === 'payments') loadPayments().then(renderPayments);
  if (name === 'client' && !$('appView').classList.contains('hidden')) loadClientDashboard();
  // Leaflet can't measure a hidden container, so recompute its size once visible.
  if (name === 'hubs' && map.instance) {
    map.instance.invalidateSize();
    if (!map.fitted) fitHubMap();
  }
}

// ================= API helpers =================
function authHeaders() {
  return session?.mode === 'auth' ? { Authorization: `Bearer ${session.token}` } : {};
}

async function api(path, options = {}) {
  const headers = { ...authHeaders() };
  if (options.body) headers['Content-Type'] = 'application/json';
  const res = await fetch(`${API_BASE}${path}`, { ...options, headers });
  if (!res.ok) {
    // an expired or revoked token (account disabled, role changed) ends the session
    if (res.status === 401 && session?.mode === 'auth') {
      logout('A sua sessão terminou. Entre novamente.');
    }
    const body = await res.json().catch(() => ({}));
    const err = new Error(res.status === 403
      ? 'Não tem permissão para esta ação.'
      : body.detail || body.message || `Erro ${res.status}`);
    err.status = res.status;
    throw err;
  }
  return res.status === 204 ? null : res.json();
}

// Files (CSV/PDF export) need the token too, so they are fetched and saved instead of linked
async function download(path, fallbackName) {
  const res = await fetch(`${API_BASE}${path}`, { headers: authHeaders() });
  if (!res.ok) throw new Error(res.status === 403 ? 'Não tem permissão para esta ação.' : `Erro ${res.status}`);
  const disposition = res.headers.get('Content-Disposition') || '';
  const name = /filename="?([^";]+)"?/.exec(disposition)?.[1] || fallbackName;
  const url = URL.createObjectURL(await res.blob());
  const a = Object.assign(document.createElement('a'), { href: url, download: name });
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

const skip = () => Promise.resolve();

async function refreshAll() {
  if (!session) return;
  // Couriers first: the reservation and payment lists depend on the selected courier.
  await Promise.all([can('couriers') ? loadCouriers() : skip(), can('companies') ? loadCompanies() : skip(),
    hasRole('COMPANY_MANAGER') ? loadClientCouriers(session.companyId) : skip()]);
  renderCouriers();
  await Promise.all([
    can('hubs') ? loadHubs() : skip(),
    can('bikes') ? loadBikes() : skip(),
    can('reservations') ? loadBookableBikes() : skip(),
    can('logs') ? loadLogs() : skip(),
    can('reservations') ? loadReservations() : skip(),
    can('tickets') ? loadTickets() : skip(),
    can('history') ? loadPayments() : skip(),
    can('users') && session.mode === 'auth' ? loadUsers() : skip(),
    can('technicians') ? loadTechnicians() : skip(),
    can('courierPolicy') ? loadCourierPolicy() : skip()
  ]);
  if (!session) return; // logged out while loading (e.g. the token expired)
  renderBikes();          // depends on hubs
  renderReservations();   // depends on bikes and couriers
  renderTickets();        // depends on bikes
  renderTicketBikeSelect();
  renderPayments();
  renderCouriers();       // company names and courier counts
  renderStats();
  renderUsers();
  renderTechnicianOptions();
  if (isCourier()) renderCourierHome();
  if (can('tickets')) renderTechnician();
  if ($('view-client').classList.contains('active')) await loadClientDashboard();
}

async function safeLoad(fn, label) {
  try { await fn(); } catch (err) { console.error(`Erro a carregar ${label}:`, err); }
}

// ================= Hubs =================
function loadHubs() {
  return safeLoad(async () => {
    state.hubs = await api('/hubs');
    renderHubs();
    renderHubMap();
    renderHubSelect();
  }, 'hubs');
}

function renderHubs() {
  const tbody = $('hubsTableBody');
  if (!state.hubs.length) return setEmpty(tbody, 5, 'Ainda não existem hubs.');

  tbody.innerHTML = state.hubs.map(h => {
    const pct = hubOccupancyPct(h);
    const full = h.availableCapacity <= 0;
    return `
      <tr class="clickable" data-map-hub="${h.id}" title="Ver no mapa">
        <td><strong>${esc(h.name)}</strong><div class="sub">${esc(h.address)}</div></td>
        <td><code>${h.latitude.toFixed(4)}, ${h.longitude.toFixed(4)}</code></td>
        <td>${h.boundaryRadiusMeters} m</td>
        <td>
          ${h.currentBikes} / ${h.capacity}
          <div class="bar"><div class="${full ? 'full' : ''}" style="width:${pct}%"></div></div>
        </td>
        <td class="actions">
          <button class="btn btn-sm" data-hub-edit="${h.id}">Editar</button>
          <button class="btn btn-sm btn-danger" data-hub-delete="${h.id}">Apagar</button>
        </td>
      </tr>`;
  }).join('');
}

const hubOccupancyPct = (h) =>
  h.capacity > 0 ? Math.min(100, Math.round((h.currentBikes / h.capacity) * 100)) : 0;

// ================= Hub map (Leaflet + OpenStreetMap) =================
const DEFAULT_CENTER = [40.6405, -8.6538]; // Aveiro
const map = { instance: null, layer: null, markers: new Map(), draft: null, fitted: false };

function initHubMap() {
  if (map.instance || !window.L) return; // Leaflet unavailable (e.g. offline)
  map.instance = L.map('hubMap').setView(DEFAULT_CENTER, 13);
  L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
  }).addTo(map.instance);
  map.layer = L.layerGroup().addTo(map.instance);

  // Clicking the map opens the "new hub" form pre-filled with that point.
  map.instance.on('click', (e) => {
    const { lat, lng } = e.latlng;
    $('hubFormCard').classList.remove('hidden');
    $('hubLat').value = lat.toFixed(6);
    $('hubLon').value = lng.toFixed(6);
    $('hubName').focus();
    setDraftMarker(lat, lng);
  });

  // Keep the draft marker in sync with manual lat/lon edits.
  ['hubLat', 'hubLon', 'hubRadius'].forEach(id => $(id).addEventListener('input', () => {
    const lat = numOrNull($('hubLat').value), lon = numOrNull($('hubLon').value);
    if (lat !== null && lon !== null) setDraftMarker(lat, lon);
    else clearDraftMarker();
  }));
  $('hubFormCard').querySelector('button[type="button"]').addEventListener('click', clearDraftMarker);
}

function setDraftMarker(lat, lon) {
  const radius = numOrNull($('hubRadius').value) ?? 50;
  if (!map.draft) {
    map.draft = L.circle([lat, lon], {
      radius, color: '#1d4ed8', weight: 2, dashArray: '4 4', fillOpacity: 0.1
    }).addTo(map.instance);
  } else {
    map.draft.setLatLng([lat, lon]).setRadius(radius);
  }
}

function clearDraftMarker() {
  if (map.draft) { map.draft.remove(); map.draft = null; }
}

function hubColor(h) {
  if (h.availableCapacity <= 0) return '#b42318';
  return hubOccupancyPct(h) >= 80 ? '#9a6700' : '#1f7a4d';
}

function renderHubMap() {
  if (!map.instance) return;
  const openId = [...map.markers].find(([, m]) => m.isPopupOpen())?.[0];
  map.layer.clearLayers();
  map.markers.clear();

  state.hubs.forEach(h => {
    if (h.latitude == null || h.longitude == null) return;
    const color = hubColor(h);
    const pos = [h.latitude, h.longitude];
    L.circle(pos, {
      radius: h.boundaryRadiusMeters, color, weight: 1, fillOpacity: 0.12, interactive: false
    }).addTo(map.layer);
    const marker = L.circleMarker(pos, {
      radius: 8, color: '#fff', weight: 2, fillColor: color, fillOpacity: 1
    }).bindPopup(`
      <strong>${esc(h.name)}</strong><br>
      <span class="sub">${esc(h.address)}</span><br>
      ${h.currentBikes} / ${h.capacity} e-bikes · raio ${h.boundaryRadiusMeters} m
    `).bindTooltip(esc(h.name)).addTo(map.layer);
    map.markers.set(h.id, marker);
  });

  if (openId !== undefined) map.markers.get(openId)?.openPopup();
  if (!map.fitted) fitHubMap();
}

function fitHubMap() {
  if (!map.instance || !map.markers.size) return;
  const bounds = L.latLngBounds([...map.markers.values()].map(m => m.getLatLng()));
  map.instance.fitBounds(bounds, { padding: [40, 40], maxZoom: 16 });
  map.fitted = true;
}

function focusHubOnMap(id) {
  const marker = map.markers.get(id);
  if (!marker) return;
  map.instance.flyTo(marker.getLatLng(), Math.max(map.instance.getZoom(), 16), { duration: 0.6 });
  marker.openPopup();
  $('hubMap').scrollIntoView({ behavior: 'smooth', block: 'center' });
}

function renderHubSelect() {
  const select = $('bikeHub');
  const current = select.value;
  select.innerHTML = '<option value="">Sem hub</option>' + state.hubs.map(h => {
    const full = h.availableCapacity <= 0;
    return `<option value="${h.id}" ${full ? 'disabled' : ''}>${esc(h.name)} (${h.currentBikes}/${h.capacity}${full ? ', cheio' : ''})</option>`;
  }).join('');
  select.value = current;
}

const hubName = (id) => state.hubs.find(h => h.id === id)?.name || (id ? `Hub #${id}` : '—');

// ================= Bikes =================
function loadBikes() {
  return safeLoad(async () => { state.bikes = await api('/bikes'); }, 'e-bikes');
}

function loadBookableBikes() {
  return api('/bikes?status=AVAILABLE').then(bikes => { state.bookableBikes = bikes; })
    .catch(err => {
      console.error('Erro a carregar e-bikes disponíveis:', err);
      state.bookableBikes = [];
    });
}

function renderBikes() {
  const tbody = $('bikesTableBody');
  const filter = $('bikeStatusFilter').value;
  const bikes = filter ? state.bikes.filter(b => b.status === filter) : state.bikes;
  if (!bikes.length) return setEmpty(tbody, 6, 'Nenhuma e-bike encontrada.');

  tbody.innerHTML = bikes.map(b => {
    const st = BIKE_STATUS[b.status] || { label: b.status, cls: '' };
    let actions = '';
    if (b.status === 'AVAILABLE') {
      actions += `<button class="btn btn-sm" data-bike-status="MAINTENANCE" data-id="${b.id}">Manutenção</button>`;
    } else if (b.status === 'MAINTENANCE') {
      actions += `<button class="btn btn-sm" data-bike-status="AVAILABLE" data-id="${b.id}">Disponibilizar</button>`;
    }
    if (b.status !== 'RETIRED') {
      actions += ` <button class="btn btn-sm" data-bike-edit="${b.id}">Editar</button>`;
      actions += ` <button class="btn btn-sm" data-bike-ticket="${b.id}">Ticket</button>`;
    }
    if (b.status === 'AVAILABLE' || b.status === 'MAINTENANCE') {
      actions += ` <button class="btn btn-sm btn-danger" data-bike-status="RETIRED" data-id="${b.id}">Retirar</button>`;
    }
    if (b.status !== 'RETIRED') {
      actions += b.active
        ? ` <button class="btn btn-sm btn-danger" data-bike-active="deactivate" data-id="${b.id}">Desativar</button>`
        : ` <button class="btn btn-sm" data-bike-active="activate" data-id="${b.id}">Ativar</button>`;
    }
    return `
      <tr>
        <td><strong>${esc(b.serialNumber)}</strong><div class="sub">${esc(b.model)}</div></td>
        <td>${b.cargoCapacityKg} kg</td>
        <td class="${b.batteryLevel < 20 ? 'low' : ''}">${b.batteryLevel}%</td>
        <td><span class="badge ${st.cls}">${st.label}</span>${b.active ? '' : ' <span class="badge">Inativa</span>'}</td>
        <td>${esc(hubName(b.hubId))}</td>
        <td class="actions">${actions}</td>
      </tr>`;
  }).join('');
}

function renderReservationBikeSelect() {
  const select = $('reservationBikeId');
  const current = select.value;
  const available = state.bookableBikes;
  select.innerHTML = '<option value="">Selecione…</option>' + available.map(b =>
    `<option value="${b.id}">${esc(b.serialNumber)} · ${b.batteryLevel}% · ${esc(hubName(b.hubId))}</option>`
  ).join('');
  if (available.some(b => String(b.id) === current)) select.value = current;
}

// ================= Reservations =================
// The courier whose data is shown: the logged-in courier, or the one chosen in the select (admin)
function selectedCourierId(selectId) {
  return isCourier() ? String(session.courierId ?? '') : $(selectId).value;
}

async function loadReservations() {
  const courierId = selectedCourierId('reservationCourierId');
  try {
    state.reservations = await api(courierId ? `/reservations?courierId=${encodeURIComponent(courierId)}` : '/reservations');
  } catch {
    state.reservations = []; // e.g. unknown courier
  }
}

function renderReservations() {
  renderReservationBikeSelect();
  const tbody = $('reservationsTableBody');
  if (!state.reservations.length) return setEmpty(tbody, 6, 'Sem reservas.');

  tbody.innerHTML = state.reservations.map(r => {
    const st = RESERVATION_STATUS[r.status] || { label: r.status, cls: '' };
    const bike = state.bikes.find(b => b.id === r.bikeId);
    let actions = '';
    if (r.status === 'RESERVED') {
      actions = `<button class="btn btn-sm" data-res-start="${r.id}" data-courier="${r.courierId}">Iniciar</button>
         <button class="btn btn-sm btn-danger" data-res-cancel="${r.id}">Cancelar</button>`;
    } else if (r.status === 'IN_USE') {
      actions = `<button class="btn btn-sm btn-primary" data-res-return="${r.bikeId}">Devolver</button>`;
    }
    return `
      <tr>
        <td>#${r.id}</td>
        <td>${bike ? esc(bike.serialNumber) : `Bike #${r.bikeId}`}</td>
        <td>${esc(courierName(r.courierId))}</td>
        <td><code>${fmtTime(r.plannedStart)} – ${fmtTime(r.plannedEnd)}</code></td>
        <td><span class="badge ${st.cls}">${st.label}</span></td>
        <td class="actions">${actions}</td>
      </tr>`;
  }).join('');
}

// ================= Maintenance tickets (US03/US04) =================
const DEFECT_LABEL = {
  BATTERY: 'Bateria', SENSOR: 'Sensor', BRAKES: 'Travões', TIRES: 'Pneus',
  FRAME: 'Quadro', ELECTRONICS: 'Eletrónica', OTHER: 'Outro'
};

const PRIORITY_LABEL = { HIGH: 'Alta', MEDIUM: 'Média', LOW: 'Baixa' };

// With a technician filled in, the backend returns that technician's queue (most urgent SLA first).
// "Only overdue" shows the open tickets past their SLA deadline (US03).
function loadTickets() {
  return safeLoad(async () => {
    const technician = $('ticketTechnicianFilter').value.trim();
    let tickets;
    if ($('ticketOverdueOnly').checked && can('dashboard')) {
      tickets = await api('/maintenance/tickets/sla-breaches');
      if (technician) tickets = tickets.filter(t => (t.technician || '').toLowerCase() === technician.toLowerCase());
    } else {
      tickets = await api(technician
        ? `/maintenance/tickets?technician=${encodeURIComponent(technician)}`
        : '/maintenance/tickets');
    }
    state.tickets = tickets;
  }, 'tickets');
}

// US03: the technician accounts an operator can assign work orders to
function loadTechnicians() {
  return safeLoad(async () => { state.technicians = await api('/operator/technicians'); }, 'técnicos');
}

function renderTechnicianOptions() {
  $('technicianOptions').innerHTML = state.technicians
    .map(t => `<option value="${esc(t.email)}"></option>`).join('');
}

function renderTickets() {
  const tbody = $('ticketsTableBody');
  if (!state.tickets.length) {
    return setEmpty(tbody, 6, $('ticketOverdueOnly').checked
      ? 'Nenhum ticket fora do prazo.' : 'Sem tickets de manutenção.');
  }

  const now = new Date();
  tbody.innerHTML = state.tickets.map(t => {
    const st = TICKET_STATUS[t.status] || { label: t.status, cls: '' };
    const bike = state.bikes.find(b => b.id === t.bikeId);
    const deadline = t.slaDeadline ? new Date(t.slaDeadline) : null;
    const overdue = deadline && t.status !== 'CLOSED' && deadline < now;
    const technician = t.status === 'CLOSED'
      ? esc(t.technician || '—')
      : `<div class="inline-assign">
           <input type="text" class="select-sm" list="technicianOptions" data-assign-input="${t.id}" value="${esc(t.technician || '')}" placeholder="Técnico" aria-label="Técnico do ticket #${t.id}">
           <button class="btn btn-sm" data-assign="${t.id}">${t.technician ? 'Reatribuir' : 'Atribuir'}</button>
         </div>`;
    const close = t.status === 'CLOSED' ? ''
      : `<button class="btn btn-sm" data-ticket-close="${t.id}">Fechar</button>`;
    return `
      <tr>
        <td><strong>#${t.id}</strong> ${bike ? esc(bike.serialNumber) : `Bike #${t.bikeId}`}<div class="sub">${esc(t.description)}</div></td>
        <td>${DEFECT_LABEL[t.defectCategory] || '—'}<div class="sub">Prioridade ${PRIORITY_LABEL[t.priority] || t.priority}</div></td>
        <td class="${overdue ? 'low' : ''}">${deadline ? deadline.toLocaleString('pt-PT') : '—'}${overdue ? ' (em atraso)' : ''}</td>
        <td><span class="badge ${st.cls}">${st.label}</span>${t.resolution ? `<div class="sub">${esc(t.resolution)}</div>` : ''}</td>
        <td>${technician}</td>
        <td class="actions">${close}</td>
      </tr>`;
  }).join('');
}

function renderTicketBikeSelect() {
  const select = $('ticketBike');
  const current = select.value;
  const candidates = state.bikes.filter(b => b.status !== 'RETIRED');
  select.innerHTML = '<option value="">Selecione…</option>' + candidates.map(b => {
    const st = BIKE_STATUS[b.status] || { label: b.status };
    return `<option value="${b.id}">${esc(b.serialNumber)} · ${esc(b.model)} (${st.label})</option>`;
  }).join('');
  if (candidates.some(b => String(b.id) === current)) select.value = current;
}

// ================= Logs =================
function loadLogs() {
  return safeLoad(async () => {
    const type = $('logTypeFilter').value;
    state.logs = await api(type ? `/inventory/logs?type=${type}` : '/inventory/logs');
    renderLogs();
  }, 'logs');
}

function renderLogs() {
  const logRow = (l, withDetails) => `
    <tr>
      <td class="sub">${l.timestamp ? new Date(l.timestamp).toLocaleString('pt-PT') : '—'}</td>
      <td><span class="badge">${l.assetType === 'E_BIKE' ? 'E-Bike' : 'Hub'}</span></td>
      <td><strong>${esc(l.assetIdentifier || '—')}</strong></td>
      <td>${esc(l.action)}</td>
      ${withDetails ? `<td class="sub">${esc(l.details || '—')}</td>` : ''}
    </tr>`;

  const tbody = $('logsTableBody');
  if (!state.logs.length) setEmpty(tbody, 5, 'Sem eventos registados.');
  else tbody.innerHTML = state.logs.map(l => logRow(l, true)).join('');

  const recent = $('recentLogsBody');
  const latest = state.logs.slice(0, 5);
  if (!latest.length) setEmpty(recent, 4, 'Sem atividade recente.');
  else recent.innerHTML = latest.map(l => logRow(l, false)).join('');
}

// ================= Stats =================
async function loadTelemetryAlerts() {
  if (!can('dashboard') || telemetryLoading || !$('view-overview').classList.contains('active')
      || $('appView').classList.contains('hidden')) return;
  telemetryLoading = true;
  const tbody = $('telemetryAlertsBody');
  try {
    const alerts = await api('/operator/telemetry/alerts');
    if (!$('view-overview').classList.contains('active') || $('appView').classList.contains('hidden')) return;
    if (!alerts.length) return setEmpty(tbody, 7, 'No active telemetry alerts.');
    tbody.innerHTML = alerts.map(a => {
      const fault = a.type === 'HARDWARE_FAULT';
      const label = fault ? 'Falha de hardware' : 'Bateria baixa';
      const badge = fault ? 'badge-danger' : 'badge-warning';
      return `<tr>
        <td><strong>${esc(a.serialNumber || `E-Bike #${a.bikeId}`)}</strong><div class="sub">#${a.bikeId}</div></td>
        <td><span class="badge ${badge}">${label}</span></td>
        <td>${esc(a.message)}</td>
        <td>${a.batteryLevel == null ? '—' : `${a.batteryLevel}%`}</td>
        <td>${esc(a.hubName || (a.hubId ? `Hub #${a.hubId}` : '—'))}</td>
        <td>${fmtDateTime(a.timestamp)}</td>
        <td class="actions">${fault ? `<button class="btn btn-sm" data-alert-ticket="${a.bikeId}">Abrir ticket</button>` : ''}</td>
      </tr>`;
    }).join('');
  } catch (err) {
    if (!$('view-overview').classList.contains('active') || $('appView').classList.contains('hidden')) return;
    console.error('Erro a carregar alertas de telemetria:', err);
    setEmpty(tbody, 7, 'Não foi possível atualizar os alertas de telemetria.');
  } finally {
    telemetryLoading = false;
  }
}

function renderStats() {
  $('statHubCount').textContent = state.hubs.length;
}

// Dashboard requests are independent so one failing section keeps the others usable.
async function refreshDashboard() {
  if (!can('dashboard') || dashboardLoading || $('appView').classList.contains('hidden') || document.hidden) return;
  dashboardLoading = true;
  const [fleet, tickets] = await Promise.allSettled([
    api('/operator/fleet-status'), api('/operator/tickets/open')
  ]);
  if (fleet.status === 'fulfilled') {
    const data = fleet.value;
    const states = data.bikesByStatus || {};
    const values = {
      statBikeCount: data.totalVehicles,
      statAvailableBikes: states.AVAILABLE,
      statReservedBikes: states.RESERVED,
      statInUseBikes: states.IN_USE,
      statMaintenanceBikes: states.MAINTENANCE,
      statRetiredBikes: states.RETIRED,
      statInactiveBikes: data.inactiveVehicles,
      statBookableBikes: data.bookableVehicles,
      statActiveRentals: data.activeRentals,
      statOpenTickets: data.openTickets
    };
    Object.entries(values).forEach(([id, value]) => { $(id).textContent = value ?? 0; });
    // each segment of the fleet bar is as wide as its share of the bikes
    ['AVAILABLE', 'IN_USE', 'RESERVED', 'MAINTENANCE', 'RETIRED'].forEach((status, i) => {
      $('fleetBar').children[i].style.flexGrow = states[status] ?? 0;
    });
    $('dashboardRentalsEmpty').classList.toggle('hidden', data.activeRentals !== 0);
    const byStatus = data.ticketsByStatus || {};
    $('ticketStatusCounts').textContent = `Abertos: ${byStatus.OPEN ?? 0} · Atribuídos: ${byStatus.ASSIGNED ?? 0} · Em curso: ${byStatus.IN_PROGRESS ?? 0}`;
    $('dashboardFleetStatus').textContent = '';
  } else {
    $('dashboardFleetStatus').textContent = 'Não foi possível atualizar os indicadores. A tentar novamente…';
  }
  if (tickets.status === 'fulfilled') {
    const list = tickets.value;
    $('dashboardTicketsStatus').textContent = list.length ? '' : 'Sem tickets de manutenção pendentes.';
    $('dashboardTickets').innerHTML = list.slice(0, 5).map(t => {
      const bike = state.bikes.find(b => b.id === t.bikeId);
      const deadline = t.slaDeadline ? fmtDateTime(t.slaDeadline) : 'Sem prazo';
      return `<li><strong>#${esc(t.id)}</strong> · ${esc(bike?.serialNumber || `Bike #${t.bikeId}`)} · ${esc(TICKET_PRIORITY[t.priority]?.label || t.priority)} · ${esc(TICKET_STATUS[t.status]?.label || t.status)}<br><span class="muted">${esc(t.technician || 'Sem técnico')} · ${esc(deadline)}</span></li>`;
    }).join('');
  } else {
    $('dashboardTicketsStatus').textContent = 'Não foi possível atualizar a fila. A tentar novamente…';
  }
  dashboardLoading = false;
}

// ================= Forms =================
function setupForms() {
  handleForm('createHubForm', async () => {
    const payload = {
      name: $('hubName').value.trim(),
      address: $('hubAddress').value.trim(),
      capacity: parseInt($('hubCapacity').value, 10),
      latitude: numOrNull($('hubLat').value),
      longitude: numOrNull($('hubLon').value),
      boundaryRadiusMeters: numOrNull($('hubRadius').value) ?? 50
    };
    await api('/hubs', { method: 'POST', body: JSON.stringify(payload) });
    toast(`Hub "${payload.name}" criado.`, 'success');
    $('hubFormCard').classList.add('hidden');
    clearDraftMarker();
    map.fitted = false; // re-fit so the new hub is in view
  });

  handleForm('createBikeForm', async () => {
    const hub = $('bikeHub').value;
    const battery = parseInt($('bikeBattery').value, 10);
    const payload = {
      serialNumber: $('bikeSerial').value.trim(),
      model: $('bikeModel').value.trim(),
      cargoCapacityKg: parseFloat($('bikeCargo').value),
      batteryLevel: Number.isNaN(battery) ? 100 : battery,
      hubId: hub ? parseInt(hub, 10) : null
    };
    await api('/bikes', { method: 'POST', body: JSON.stringify(payload) });
    toast(`E-bike "${payload.serialNumber}" registada.`, 'success');
    $('bikeFormCard').classList.add('hidden');
  });

  handleForm('createReservationForm', async () => {
    const payload = {
      courierId: parseInt($('reservationCourierId').value, 10),
      bikeId: parseInt($('reservationBikeId').value, 10)
    };
    const data = await api('/reservations', { method: 'POST', body: JSON.stringify(payload) });
    toast(`Reserva #${data.id} criada. A e-bike fica bloqueada 15 minutos.`, 'success');
  }, { reset: false });

  handleForm('createTicketForm', async () => {
    const hours = parseInt($('ticketTargetHours').value, 10);
    const payload = {
      bikeId: parseInt($('ticketBike').value, 10),
      description: $('ticketDescription').value.trim(),
      priority: $('ticketPriority').value,
      defectCategory: $('ticketCategory').value,
      targetResolutionHours: Number.isNaN(hours) ? null : hours,
      technician: $('ticketTechnician').value.trim() || null
    };
    const ticket = await api('/maintenance/tickets', { method: 'POST', body: JSON.stringify(payload) });
    toast(`Ticket #${ticket.id} criado. A e-bike passou a manutenção.`, 'success');
    $('ticketFormCard').classList.add('hidden');
  });

  $('ticketTechnicianFilter').addEventListener('input', async () => {
    await loadTickets();
    renderTickets();
  });
  $('ticketOverdueOnly').addEventListener('change', async () => {
    await loadTickets();
    renderTickets();
  });

  $('hubSearchForm').addEventListener('submit', searchHubs);

  $('immediateUseBtn').addEventListener('click', () => runAction(async () => {
    const courierId = parseInt($('reservationCourierId').value, 10);
    const bikeId = parseInt($('reservationBikeId').value, 10);
    if (Number.isNaN(courierId) || Number.isNaN(bikeId)) throw new Error('Selecione estafeta e e-bike.');
    const data = await api('/reservations/immediate', { method: 'POST', body: JSON.stringify({ courierId, bikeId }) });
    toast(`Sessão #${data.id} iniciada.`, 'success');
  }));


  handleForm('createCompanyForm', async () => {
    const c = await api('/companies', { method: 'POST', body: JSON.stringify({ name: $('companyName').value.trim() }) });
    toast(`Empresa "${c.name}" criada.`, 'success');
  });

  handleForm('companyPolicyForm', async () => {
    const companyId = $('companyPolicyForm').dataset.companyId;
    const payload = {
      maxUsageDurationMinutes: integerOrNull($('cpDuration').value),
      depositAmount: numOrNull($('cpDeposit').value),
      overtimeRatePerMinute: numOrNull($('cpOvertimeRate').value),
      maxActiveReservationsPerCourier: integerOrNull($('cpMaxActive').value)
    };
    await api(`/companies/${companyId}/policy`, { method: 'PUT', body: JSON.stringify(payload) });
    $('companyPolicyDialog').close();
    toast('Política da empresa atualizada.', 'success');
  }, { reset: false });

  $('companyPolicyReset').addEventListener('click', () => {
    const companyId = $('companyPolicyForm').dataset.companyId;
    if (!confirm('Repor todos os valores padrão da plataforma para esta empresa?')) return;
    runAction(async () => {
      await api(`/companies/${companyId}/policy`, { method: 'DELETE' });
      $('companyPolicyDialog').close();
      toast('Política reposta para os defaults.', 'success');
    });
  });

  handleForm('createCourierForm', async () => {
    const company = $('courierCompany').value;
    const payload = {
      name: $('courierName').value.trim(),
      email: $('courierEmail').value.trim(),
      phone: $('courierPhone').value.trim() || null,
      companyId: company ? parseInt(company, 10) : null
    };
    const c = await api('/couriers', { method: 'POST', body: JSON.stringify(payload) });
    toast(`Estafeta "${c.name}" criado.`, 'success');
  });

  $('kpiCompany').addEventListener('change', loadClientDashboard);
  $('kpiPolicyBtn').addEventListener('click', async () => {
    const companyId = await clientCompanyId();
    if (companyId) openCompanyPolicy(Number(companyId));
  });
  $('kpiFilterForm').addEventListener('submit', (e) => { e.preventDefault(); loadClientDashboard(); });
  $('kpiRestrictionsBtn').addEventListener('click', async () => {
    const companyId = await clientCompanyId();
    if (companyId) openRestrictions(Number(companyId));
  });
  $('clientCouriersBody').addEventListener('click', (e) => {
    const btn = e.target.closest('[data-client-history]');
    if (!btn) return;
    $('paymentCourierId').value = btn.dataset.clientHistory;
    showView('payments');
  });
  $('restrictionsClear').addEventListener('click', () => {
    $('resWindowStart').value = '';
    $('resWindowEnd').value = '';
    $('resTypes').querySelectorAll('input[type=checkbox]').forEach(box => { box.checked = false; });
  });
  handleForm('restrictionsForm', async () => {
    const companyId = $('restrictionsForm').dataset.companyId;
    const eligibleByType = {};
    $('resTypes').querySelectorAll('.restriction-type').forEach(group => {
      const couriers = [...group.querySelectorAll('input:checked')].map(box => Number(box.value));
      if (couriers.length) eligibleByType[group.dataset.type] = couriers;
    });
    const payload = {
      windowStart: $('resWindowStart').value || null,
      windowEnd: $('resWindowEnd').value || null,
      eligibleByType
    };
    const saved = await api(`/companies/${companyId}/policy/restrictions`, { method: 'PUT', body: JSON.stringify(payload) });
    $('restrictionsDialog').close();
    renderRestrictionsSummary(saved);
    toast('Restrições guardadas.', 'success');
  }, { reset: false });

  $('paymentCourierId').addEventListener('change', reloadHistory);
  $('historyFilterForm').addEventListener('submit', (e) => { e.preventDefault(); reloadHistory(); });
  $('historyToday').addEventListener('click', () => {
    const today = localDate(new Date());
    $('historyFrom').value = today;
    $('historyTo').value = today;
    reloadHistory();
  });
  $('historyClear').addEventListener('click', () => {
    $('historyFrom').value = '';
    $('historyTo').value = '';
    reloadHistory();
  });
  document.querySelectorAll('[data-export]').forEach(btn => btn.addEventListener('click', async () => {
    const courierId = selectedCourierId('paymentCourierId');
    if (!courierId) return toast('Escolha um estafeta.', 'error');
    try {
      await download(`/couriers/${encodeURIComponent(courierId)}/history/export?${historyQuery({ format: btn.dataset.export })}`,
        `historico.${btn.dataset.export}`);
    } catch (err) {
      toast(err.message, 'error');
    }
  }));
  // A trip row expands to show each of its charges (DEC-29)
  $('paymentsTableBody').addEventListener('click', (e) => {
    const row = e.target.closest('[data-trip]');
    if (!row) return;
    const details = document.querySelector(`[data-trip-details="${row.dataset.trip}"]`);
    details.hidden = !details.hidden;
    row.classList.toggle('expanded', !details.hidden);
  });

  // US11: the same call a hub's dock makes when the bike is docked there
  handleForm('returnForm', async () => {
    const body = {
      bikeId: Number($('returnForm').dataset.bikeId),
      batteryLevel: parseInt($('returnBattery').value, 10)
    };
    // US11: when the policy requires it, a courier's return carries the position for the geofence
    if (state.courierPolicy?.returnPositionRequired) {
      Object.assign(body, await currentPosition());
    }
    await api(`/hubs/${$('returnHub').value}/docked`, {
      method: 'POST',
      body: JSON.stringify(body)
    });
    $('returnDialog').close();
    toast('E-bike devolvida.', 'success');
  }, { reset: false });

  handleForm('bikeEditForm', async () => {
    const id = $('bikeEditForm').dataset.id;
    await api(`/bikes/${id}`, {
      method: 'PUT',
      body: JSON.stringify({
        model: $('beModel').value.trim(),
        cargoCapacityKg: parseFloat($('beCargo').value),
        batteryLevel: parseInt($('beBattery').value, 10)
      })
    });
    const bike = state.bikes.find(b => String(b.id) === id);
    const hub = $('beHub').value;
    if (hub && bike && String(bike.hubId) !== hub) {
      await api(`/bikes/${id}/hub?hubId=${hub}`, { method: 'PATCH' });
    }
    $('bikeEditDialog').close();
    toast('E-bike atualizada.', 'success');
  }, { reset: false });

  handleForm('hubEditForm', async () => {
    const id = $('hubEditForm').dataset.id;
    await api(`/hubs/${id}`, {
      method: 'PUT',
      body: JSON.stringify({
        name: $('heName').value.trim(),
        address: $('heAddress').value.trim(),
        capacity: parseInt($('heCapacity').value, 10),
        latitude: numOrNull($('heLat').value),
        longitude: numOrNull($('heLon').value),
        boundaryRadiusMeters: numOrNull($('heRadius').value) ?? 50
      })
    });
    $('hubEditDialog').close();
    map.fitted = false;
    toast('Hub atualizado.', 'success');
  }, { reset: false });

  document.querySelectorAll('[data-close]').forEach(btn =>
    btn.addEventListener('click', () => $(btn.dataset.close).close()));

  $('bikeStatusFilter').addEventListener('change', renderBikes);
  $('logTypeFilter').addEventListener('change', loadLogs);
  $('reservationCourierId').addEventListener('change', async () => {
    await loadReservations();
    renderReservations();
  });

  $('expireHoldsBtn').addEventListener('click', () => runAction(async () => {
    const expired = await api('/reservations/expire', { method: 'POST' });
    toast(expired.length ? `${expired.length} reserva(s) expirada(s).` : 'Nenhuma reserva expirada.');
  }));
}

// Wraps a form submission: disables the button, reports errors, refreshes data.
/** The device's position, as the docking request expects it; rejects with a readable message. */
function currentPosition() {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) {
      reject(new Error('Este dispositivo não indica a localização, que é obrigatória para devolver a e-bike.'));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      pos => resolve({ latitude: pos.coords.latitude, longitude: pos.coords.longitude }),
      () => reject(new Error('Permita o acesso à localização para devolver a e-bike.')),
      { enableHighAccuracy: true, timeout: 10000 });
  });
}

function handleForm(formId, onSubmit, { reset = true } = {}) {
  const form = $(formId);
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const btn = form.querySelector('button[type="submit"]');
    btn.disabled = true;
    try {
      await onSubmit();
      if (reset) form.reset();
      await refreshAll();
    } catch (err) {
      toast(err.message, 'error');
    } finally {
      btn.disabled = false;
    }
  });
}

async function runAction(fn) {
  try {
    await fn();
    await refreshAll();
  } catch (err) {
    toast(err.message, 'error');
  }
}

// ================= Technician workspace (US04) =================
// A logged-in technician works under their account's email (the API enforces it); the demo
// technician under the name chosen at login; an admin types whose queue to see.
function technicianName() {
  if (hasRole('TECHNICIAN')) return session.mode === 'auth' ? session.email : session.technician;
  return $('technicianName').value.trim();
}

async function renderTechnician() {
  const tbody = $('technicianTableBody');
  const name = technicianName();
  if (!name) return setEmpty(tbody, 5, 'Indique o seu nome para ver as tarefas.');
  let tickets;
  try {
    tickets = await api(`/maintenance/tickets?technician=${encodeURIComponent(name)}`);
  } catch (err) {
    return toast(err.message, 'error');
  }
  tickets = tickets.filter(t => t.status !== 'CLOSED');   // backend order: most urgent SLA first (US04)
  if (!tickets.length) return setEmpty(tbody, 5, 'Sem tarefas atribuídas.');
  const now = new Date();
  tbody.innerHTML = tickets.map(t => {
    const st = TICKET_STATUS[t.status] || { label: t.status, cls: '' };
    const bike = state.bikes.find(b => b.id === t.bikeId);
    const deadline = t.slaDeadline ? new Date(t.slaDeadline) : null;
    const overdue = deadline && deadline < now;
    const start = t.status === 'ASSIGNED'
      ? `<button class="btn btn-sm" data-tech-start="${t.id}">Iniciar</button>` : '';
    return `
      <tr>
        <td><strong>#${t.id}</strong> ${bike ? esc(bike.serialNumber) : `Bike #${t.bikeId}`}<div class="sub">${esc(t.description)}</div></td>
        <td>${DEFECT_LABEL[t.defectCategory] || '—'}<div class="sub">Prioridade ${PRIORITY_LABEL[t.priority] || t.priority}</div></td>
        <td class="${overdue ? 'low' : ''}">${deadline ? deadline.toLocaleString('pt-PT') : '—'}${overdue ? ' (em atraso)' : ''}</td>
        <td><span class="badge ${st.cls}">${st.label}</span></td>
        <td>${start} <button class="btn btn-sm btn-primary" data-tech-complete="${t.id}">Concluir</button></td>
      </tr>`;
  }).join('');
}

function askCompletion() {
  const dialog = $('completeDialog');
  $('completeForm').reset();
  return new Promise(resolve => {
    dialog.addEventListener('close', () => {
      if (dialog.returnValue !== 'ok') return resolve(null);
      const battery = parseInt($('completeBattery').value, 10);
      resolve({
        resolution: $('completeResolution').value.trim(),
        partsReplaced: $('completeParts').value.trim() || null,
        batteryLevel: Number.isNaN(battery) ? null : battery,
        faultResolved: $('completeFault').checked
      });
    }, { once: true });
    dialog.returnValue = 'cancel';
    dialog.showModal();
  });
}

function setupTechnician() {
  $('technicianName').value = localStorage.getItem('technicianName') || '';
  $('technicianName').addEventListener('change', () => {
    localStorage.setItem('technicianName', technicianName());
    renderTechnician();
  });
  $('technicianTableBody').addEventListener('click', async (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    const technician = technicianName();
    if (btn.dataset.techStart) {
      runAction(async () => {
        await api(`/maintenance/tickets/${btn.dataset.techStart}/start?technician=${encodeURIComponent(technician)}`, { method: 'PATCH' });
        toast('Intervenção iniciada.', 'success');
      });
    } else if (btn.dataset.techComplete) {
      const report = await askCompletion();
      if (!report) return;
      runAction(async () => {
        const result = await api(`/maintenance/tickets/${btn.dataset.techComplete}/complete`, {
          method: 'POST',
          body: JSON.stringify({ technician, ...report })
        });
        if (result.returnedToService) {
          toast('Ticket concluído. A e-bike voltou a estar disponível.', 'success');
        } else {
          toast(`Ticket concluído, mas a e-bike continua em manutenção: ${result.blockers.join('; ')}`, 'error');
        }
      });
    }
  });
}

// ================= Table actions (event delegation) =================
function setupTableActions() {
  $('telemetryAlertsBody').addEventListener('click', (e) => {
    const btn = e.target.closest('[data-alert-ticket]');
    if (!btn) return;
    renderTicketBikeSelect();
    if (![...$('ticketBike').options].some(o => o.value === btn.dataset.alertTicket)) {
      toast('Esta e-bike não está disponível para abrir um ticket.', 'error');
      return;
    }
    $('ticketBike').value = btn.dataset.alertTicket;
    $('ticketFormCard').classList.remove('hidden');
    showView('maintenance');
    $('ticketDescription').focus();
  });
  $('hubsTableBody').addEventListener('click', (e) => {
    const btn = e.target.closest('button');
    if (btn?.dataset.hubEdit) return openHubEdit(Number(btn.dataset.hubEdit));
    if (btn?.dataset.hubDelete) {
      const hub = state.hubs.find(h => String(h.id) === btn.dataset.hubDelete);
      if (!confirm(`Apagar o hub "${hub?.name}"?`)) return;
      return runAction(async () => {
        await api(`/hubs/${btn.dataset.hubDelete}`, { method: 'DELETE' });
        map.fitted = false;
        toast('Hub apagado.', 'success');
      });
    }
    const row = e.target.closest('[data-map-hub]');
    if (row) focusHubOnMap(Number(row.dataset.mapHub));
  });

  $('bikesTableBody').addEventListener('click', (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    const id = btn.dataset.id;
    if (btn.dataset.bikeEdit) {
      openBikeEdit(Number(btn.dataset.bikeEdit));
    } else if (btn.dataset.bikeTicket) {
      $('ticketFormCard').classList.remove('hidden');
      $('ticketBike').value = btn.dataset.bikeTicket;
      showView('maintenance');
      $('ticketDescription').focus();
    } else if (btn.dataset.bikeStatus) {
      if (btn.dataset.bikeStatus === 'RETIRED' && !confirm('Retirar esta e-bike da frota? Não pode ser revertido.')) return;
      runAction(async () => {
        await api(`/bikes/${id}/status?status=${btn.dataset.bikeStatus}`, { method: 'PATCH' });
        toast('Estado atualizado.', 'success');
      });
    } else if (btn.dataset.bikeActive) {
      runAction(async () => {
        await api(`/operator/bikes/${id}/${btn.dataset.bikeActive}`, { method: 'POST' });
        toast(btn.dataset.bikeActive === 'activate' ? 'E-bike ativada.' : 'E-bike desativada.', 'success');
      });
    }
  });

  $('reservationsTableBody').addEventListener('click', (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    if (btn.dataset.resReturn) {
      openReturn(Number(btn.dataset.resReturn));
    } else if (btn.dataset.resCancel) {
      runAction(async () => {
        await api(`/reservations/${btn.dataset.resCancel}/cancel`, { method: 'POST' });
        toast(`Reserva #${btn.dataset.resCancel} cancelada.`, 'success');
      });
    } else if (btn.dataset.resStart) {
      runAction(async () => {
        await api(`/reservations/${btn.dataset.resStart}/start?courierId=${btn.dataset.courier}`, { method: 'POST' });
        toast(`Reserva #${btn.dataset.resStart} iniciada.`, 'success');
      });
    }
  });

  $('ticketsTableBody').addEventListener('click', async (e) => {
    const closeBtn = e.target.closest('[data-ticket-close]');
    if (closeBtn) {
      const id = closeBtn.dataset.ticketClose;
      const resolution = await askText(`Fechar ticket #${id}`, 'Resolução');
      if (!resolution) return;
      return runAction(async () => {
        await api(`/maintenance/tickets/${id}/close?resolution=${encodeURIComponent(resolution)}`, { method: 'POST' });
        toast(`Ticket #${id} fechado.`, 'success');
      });
    }
    const btn = e.target.closest('[data-assign]');
    if (!btn) return;
    const id = btn.dataset.assign;
    const technician = document.querySelector(`[data-assign-input="${id}"]`).value.trim();
    if (!technician) return toast('Indique o técnico.', 'error');
    runAction(async () => {
      await api(`/maintenance/tickets/${id}/assign?technician=${encodeURIComponent(technician)}`, { method: 'PATCH' });
      toast(`Ticket #${id} atribuído a ${technician}.`, 'success');
    });
  });

  $('companiesTableBody').addEventListener('click', (e) => {
    const policyButton = e.target.closest('[data-company-policy]');
    if (policyButton) return openCompanyPolicy(Number(policyButton.dataset.companyPolicy));
    const btn = e.target.closest('[data-company-delete]');
    if (!btn || !confirm('Apagar esta empresa?')) return;
    runAction(async () => {
      await api(`/companies/${btn.dataset.companyDelete}`, { method: 'DELETE' });
      toast('Empresa apagada.', 'success');
    });
  });

  $('nearbyHubsTableBody').addEventListener('click', (e) => {
    const btn = e.target.closest('[data-hub-id]');
    if (btn) loadHubBikes(btn.dataset.hubId, btn.dataset.hubName);
  });

  // US09 / US10 (path B): the courier reserves a bike, or starts using it straight away
  $('hubBikesTableBody').addEventListener('click', async (e) => {
    const reserve = e.target.closest('[data-bike-reserve]');
    const use = e.target.closest('[data-bike-use]');
    if (reserve) {
      await courierReserve(Number(reserve.dataset.bikeReserve), reserve.dataset.serial);
    } else if (use) {
      await courierUseNow(Number(use.dataset.bikeUse), use.dataset.serial);
    }
  });
}

// ================= Hub finder =================
async function searchHubs(e) {
  e.preventDefault();
  const btn = e.target.querySelector('button[type="submit"]');
  btn.disabled = true;
  const params = new URLSearchParams({
    address: $('searchAddress').value.trim(),
    radiusKm: $('searchRadius').value
  });
  try {
    const hubs = await api(`/hubs/nearby?${params}`);
    const tbody = $('nearbyHubsTableBody');
    if (!hubs.length) return setEmpty(tbody, 4, 'Nenhum hub neste raio.');
    tbody.innerHTML = hubs.map(h => `
      <tr>
        <td><strong>${esc(h.name)}</strong><div class="sub">${esc(h.address)}</div></td>
        <td>${h.distanceKm.toFixed(2)} km</td>
        <td><span class="badge ${h.availableBikes > 0 ? 'badge-success' : 'badge-danger'}">${h.availableBikes}</span></td>
        <td class="actions"><button class="btn btn-sm" data-hub-id="${h.id}" data-hub-name="${esc(h.name)}">Ver</button></td>
      </tr>`).join('');
  } catch (err) {
    toast(err.message, 'error');
  } finally {
    btn.disabled = false;
  }
}

// US08: only bikes that can be booked now (battery, state, company eligibility), highest battery first
async function loadHubBikes(hubId, name) {
  $('hubBikesTitle').textContent = `E-Bikes em ${name}`;
  $('hubBikesTitle').dataset.hubId = hubId;
  $('hubBikesTitle').dataset.hubName = name;
  const tbody = $('hubBikesTableBody');
  try {
    const query = isCourier() && session.courierId != null ? `?courierId=${encodeURIComponent(session.courierId)}` : '';
    const bikes = await api(`/hubs/${hubId}/bikes${query}`);
    if (!bikes.length) return setEmpty(tbody, 4, 'Sem e-bikes disponíveis neste hub.');
    tbody.innerHTML = bikes.map(b => `
      <tr>
        <td><strong>${esc(b.serialNumber)}</strong><div class="sub">${esc(b.model)}</div></td>
        <td>${b.cargoCapacityKg} kg</td>
        <td>${b.batteryLevel}%</td>
        <td class="actions">${isCourier() ? `
          <button class="btn btn-sm btn-primary" data-bike-reserve="${b.id}" data-serial="${esc(b.serialNumber)}">Reservar</button>
          <button class="btn btn-sm" data-bike-use="${b.id}" data-serial="${esc(b.serialNumber)}">Usar agora</button>` : ''}
        </td>
      </tr>`).join('');
  } catch (err) {
    toast(err.message, 'error');
  }
}

// ================= Couriers & companies =================
function loadCouriers() {
  return safeLoad(async () => { state.couriers = await api('/couriers'); }, 'estafetas');
}

function loadCompanies() {
  return safeLoad(async () => { state.companies = await api('/companies'); }, 'empresas');
}

const courierName = (id) => state.couriers.find(c => c.id === id)?.name || (id ? `Estafeta #${id}` : '—');
const companyName = (id) => state.companies.find(c => c.id === id)?.name || '—';

function fillSelect(id, html) {
  const select = $(id);
  const current = select.value;
  select.innerHTML = html;
  if ([...select.options].some(o => o.value === current)) select.value = current;
}

function renderCouriers() {
  const options = state.couriers.map(c => `<option value="${c.id}">${esc(c.name)}</option>`).join('');
  fillSelect('reservationCourierId', options);
  // DEC-43: a company manager sees the history of their own company's couriers only
  const historyCouriers = hasRole('COMPANY_MANAGER') ? state.clientCouriers : state.couriers;
  fillSelect('paymentCourierId', historyCouriers.map(c => `<option value="${c.id}">${esc(c.name)}</option>`).join(''));
  fillSelect('courierCompany', '<option value="">Sem empresa (não elegível)</option>' +
    state.companies.map(c => `<option value="${c.id}">${esc(c.name)}</option>`).join(''));

  const couriers = $('couriersTableBody');
  if (!state.couriers.length) setEmpty(couriers, 3, 'Ainda não existem estafetas.');
  else couriers.innerHTML = state.couriers.map(c => `
    <tr>
      <td><strong>${esc(c.name)}</strong><div class="sub">#${c.id}</div></td>
      <td>${esc(c.email)}<div class="sub">${esc(c.phone || '')}</div></td>
      <td>${c.companyId ? esc(companyName(c.companyId)) : '<span class="badge badge-danger">Sem empresa</span>'}</td>
    </tr>`).join('');

  const companies = $('companiesTableBody');
  if (!state.companies.length) setEmpty(companies, 3, 'Ainda não existem empresas.');
  else companies.innerHTML = state.companies.map(c => `
    <tr>
      <td><strong>${esc(c.name)}</strong></td>
      <td>${state.couriers.filter(x => x.companyId === c.id).length}</td>
      <td class="actions">
        <button class="btn btn-sm" data-company-policy="${c.id}">Política</button>
        <button class="btn btn-sm btn-danger" data-company-delete="${c.id}">Apagar</button>
      </td>
    </tr>`).join('');
}

// ================= History (US 12) =================
// Trips (completed sessions) with their itemized charges, the session in use and the owed amount.
async function loadPayments() {
  if (!can('history')) return;
  const courierId = selectedCourierId('paymentCourierId');
  if (!courierId) { state.history = null; return; }
  try {
    state.history = await api(`/couriers/${encodeURIComponent(courierId)}/history?${historyQuery()}`);
  } catch (e) {
    state.history = null;
    toast(e.message, 'error');
  }
}

async function reloadHistory() {
  await loadPayments();
  renderPayments();
}

// Query string for the chosen range (DEC-34); without dates the backend uses the last 6 months.
function historyQuery(extra = {}) {
  const params = new URLSearchParams(extra);
  if ($('historyFrom').value) params.set('from', $('historyFrom').value);
  if ($('historyTo').value) params.set('to', $('historyTo').value);
  return params.toString();
}

function renderPayments() {
  const tbody = $('paymentsTableBody');
  const h = state.history;
  renderHistorySummary(h);
  if (!h || !h.trips.length) return setEmpty(tbody, 10, 'Sem viagens neste período.');
  tbody.innerHTML = h.trips.map(t => `
      <tr class="trip-row" data-trip="${t.id}">
        <td>#${t.id}</td>
        <td>${fmtDateTime(t.start)}</td>
        <td>${fmtDateTime(t.end)}</td>
        <td>${esc(t.duration)}</td>
        <td>#${t.startHubId}</td>
        <td>#${t.endHubId}</td>
        <td>${esc(t.bikeSerialNumber)}</td>
        <td>${fmtMoney(t.usageFee)}</td>
        <td>${t.penalty == null ? '—' : fmtMoney(t.penalty)}</td>
        <td><strong>${fmtMoney(t.total)}</strong></td>
      </tr>
      <tr class="trip-details" data-trip-details="${t.id}" hidden>
        <td colspan="10">${renderCharges(t.charges)}</td>
      </tr>`).join('');
}

function renderHistorySummary(h) {
  const box = $('historySummary');
  if (!h) { box.innerHTML = ''; return; }
  const owed = `<span class="${h.owedLimitReached ? 'overdue' : ''}">Em dívida: ${fmtMoney(h.owedAmount)}</span>`
    + (h.owedLimitReached ? ' <span class="badge badge-danger">Limite atingido: pague antes de voltar a usar uma e-bike</span>' : '');
  const current = h.currentSession
    ? `Sessão em curso: #${h.currentSession.id}, e-bike #${h.currentSession.bikeId}, desde ${fmtDateTime(h.currentSession.actualStart)}`
    : 'Sem sessão em curso.';
  box.innerHTML = `<div>${owed}</div><div class="sub">${current}</div>`
    + `<div class="sub">Período: ${h.from} a ${h.to} · ${h.trips.length} viagem(ns)</div>`;
}

function renderCharges(charges) {
  if (!charges.length) return '<span class="sub">Sem cobranças.</span>';
  return `<table class="table charges"><tbody>${charges.map(p => {
    const st = PAYMENT_STATUS[p.status] || { label: p.status, cls: '' };
    const sign = p.type === 'REFUND' ? '+' : '−';
    return `<tr>
        <td>${PAYMENT_TYPE[p.type] || esc(p.type)}</td>
        <td class="sub">${fmtDateTime(p.createdAt)}</td>
        <td>${sign} ${fmtMoney(p.amount)}</td>
        <td><span class="badge ${st.cls}">${st.label}</span></td>
      </tr>`;
  }).join('')}</tbody></table>`;
}

function fmtMoney(amount) {
  return `${Number(amount).toFixed(2)} €`;
}

// yyyy-mm-dd in the browser's local time (the platform's time, DEC-36)
function localDate(d) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

// ================= Client dashboard: KPIs and SLA (US07) =================
let kpiRequest = 0;

// The company shown: the manager's own, or the one an admin picks
async function clientCompanyId() {
  if (hasRole('COMPANY_MANAGER')) return session.companyId == null ? '' : String(session.companyId);
  // The view can be opened before the companies have been loaded
  if (!state.companies.length) await loadCompanies();
  fillSelect('kpiCompany', state.companies.map(c => `<option value="${c.id}">${esc(c.name)}</option>`).join(''));
  return $('kpiCompany').value;
}

async function loadClientDashboard() {
  const companyId = await clientCompanyId();
  $('kpiPolicyBtn').disabled = !companyId;
  $('kpiRestrictionsBtn').disabled = !companyId;
  if (!companyId) return clearClientDashboard('Ainda não existem empresas.');

  const params = new URLSearchParams();
  if ($('kpiFrom').value) params.set('from', $('kpiFrom').value);
  if ($('kpiTo').value) params.set('to', $('kpiTo').value);
  const request = ++kpiRequest;
  try {
    const id = encodeURIComponent(companyId);
    const [data, restrictions] = await Promise.all([
      api(`/companies/${id}/dashboard?${params}`),
      api(`/companies/${id}/policy/restrictions`),
      loadClientCouriers(companyId)
    ]);
    if (request !== kpiRequest) return;   // ignore an overtaken reply
    renderClientDashboard(data);
    renderClientCouriers();
    renderRestrictionsSummary(restrictions);
  } catch (err) {
    if (request === kpiRequest) clearClientDashboard(err.message);
  }
}

function setKpi(id, value, detail = '') {
  $(id).textContent = value;
  $(`${id}Detail`).textContent = detail;
}

function clearClientDashboard(message) {
  ['kpiUtilization', 'kpiAvailability', 'kpiUses', 'kpiUsesPerDay', 'kpiSla', 'kpiRepair',
    'kpiLatency', 'kpiErrorRate', 'kpiLag', 'kpiUsageFees', 'kpiOvertime', 'kpiCostTotal', 'kpiOwed']
    .forEach(id => setKpi(id, '—'));
  setEmpty($('kpiPerDayBody'), 2, 'Sem dados.');
  setEmpty($('clientCouriersBody'), 5, 'Sem dados.');
  $('clientRestrictions').textContent = '';
  $('kpiStatus').textContent = message;
}

function renderClientDashboard(d) {
  const { utilization: u, availability: a, usage, maintenance: m, costs: c, serviceMetrics: s } = d;
  $('kpiStatus').textContent = `Período: ${d.from} a ${d.to}`;
  setKpi('kpiUtilization', fmtPercent(u.rate), `${u.usedHours.toFixed(1)} h de ${u.fleetHours.toFixed(0)} h-veículo`);
  setKpi('kpiAvailability', fmtPercent(a.rate), `${a.vehiclesInService} de ${a.fleetSize} e-bikes em serviço`);
  setKpi('kpiUses', usage.totalUses);
  setKpi('kpiUsesPerDay', usage.averagePerDay.toFixed(2));
  setKpi('kpiSla', fmtPercent(m.slaComplianceRate), `${m.slaMet} cumpridos · ${m.slaBreached} em falta`);
  setKpi('kpiRepair', m.averageRepairHours == null ? '—' : `${m.averageRepairHours.toFixed(1)} h`,
    `${m.repairedTickets} ticket(s) fechado(s)`);
  // DEC-46: what the company's couriers were charged in the period
  setKpi('kpiUsageFees', fmtMoney(c.usageFees));
  setKpi('kpiOvertime', fmtMoney(c.overtimePenalties));
  setKpi('kpiCostTotal', fmtMoney(c.total));
  setKpi('kpiOwed', fmtMoney(c.owed), Number(c.owed) > 0 ? 'cobranças falhadas por pagar' : '');
  setKpi('kpiLatency', fmtMillis(s.apiLatencyP95Ms), `média ${fmtMillis(s.apiLatencyMeanMs)}`);
  setKpi('kpiErrorRate', fmtPercent(s.apiErrorRate), `${s.apiRequests} pedido(s)`);
  setKpi('kpiLag', fmtMillis(s.telemetryLagP95Ms),
    `média ${fmtMillis(s.telemetryLagMeanMs)} · ${s.telemetryReadings} leitura(s)`);

  const max = Math.max(1, ...usage.perDay.map(day => day.uses));
  $('kpiPerDayBody').innerHTML = [...usage.perDay].reverse().map(day => `
    <tr>
      <td>${esc(day.date)}</td>
      <td>${day.uses}<div class="bar"><div style="width:${Math.round((day.uses / max) * 100)}%"></div></div></td>
    </tr>`).join('');
}

// DEC-44: the company's couriers with what each one owes (read-only, DEC-45)
async function loadClientCouriers(companyId) {
  try {
    state.clientCouriers = companyId == null || companyId === ''
      ? [] : await api(`/companies/${encodeURIComponent(companyId)}/couriers`);
  } catch (err) {
    state.clientCouriers = [];
    console.error('Erro a carregar os estafetas da empresa:', err);
  }
  if (hasRole('COMPANY_MANAGER')) renderCouriers();
}

function renderClientCouriers() {
  const tbody = $('clientCouriersBody');
  if (!state.clientCouriers.length) return setEmpty(tbody, 5, 'A empresa ainda não tem estafetas.');
  tbody.innerHTML = state.clientCouriers.map(c => `
    <tr>
      <td><strong>${esc(c.name)}</strong></td>
      <td>${esc(c.email)}</td>
      <td>${esc(c.phone || '—')}</td>
      <td class="${Number(c.owedAmount) > 0 ? 'overdue' : ''}">${fmtMoney(c.owedAmount)}</td>
      <td class="actions"><button class="btn btn-sm" data-client-history="${c.id}">Histórico</button></td>
    </tr>`).join('');
}

// ================= Usage restrictions (US13, DEC-48) =================
const clientCourierName = (id) => state.clientCouriers.find(c => c.id === id)?.name || `Estafeta #${id}`;
const hhmm = (time) => (time ? String(time).slice(0, 5) : '');

function renderRestrictionsSummary(r) {
  const box = $('clientRestrictions');
  const types = Object.entries(r.eligibleByType || {});
  if (!r.windowStart && !types.length) {
    box.innerHTML = '<p class="muted">Sem restrições: as e-bikes podem ser usadas a qualquer hora por todos os estafetas.</p>';
    return;
  }
  const schedule = r.windowStart
    ? `Horário: das ${hhmm(r.windowStart)} às ${hhmm(r.windowEnd)}`
    : 'Horário: a qualquer hora';
  box.innerHTML = `<p class="restriction-summary">${esc(schedule)}</p>`
    + (types.length
      ? types.map(([type, ids]) => `<p class="restriction-summary"><strong>${esc(type)}</strong>: `
        + `${ids.map(id => esc(clientCourierName(id))).join(', ')}</p>`).join('')
      : '<p class="muted">Todos os tipos de e-bike podem ser usados por todos os estafetas.</p>');
}

async function openRestrictions(companyId) {
  try {
    const id = encodeURIComponent(companyId);
    const [restrictions, vehicleTypes] = await Promise.all([
      api(`/companies/${id}/policy/restrictions`),
      api(`/companies/${id}/vehicle-types`),
      loadClientCouriers(companyId)
    ]);
    const eligible = restrictions.eligibleByType || {};
    // types that still have rules but no bike in service are kept, so they can be removed
    const types = [...new Set([...vehicleTypes, ...Object.keys(eligible)])].sort();
    $('restrictionsForm').dataset.companyId = companyId;
    $('resWindowStart').value = hhmm(restrictions.windowStart);
    $('resWindowEnd').value = hhmm(restrictions.windowEnd);
    $('resTypes').innerHTML = !types.length
      ? '<p class="muted">Ainda não existem e-bikes em serviço.</p>'
      : !state.clientCouriers.length
        ? '<p class="muted">A empresa ainda não tem estafetas.</p>'
        : types.map(type => `
          <fieldset class="restriction-type" data-type="${esc(type)}">
            <legend>${esc(type)}</legend>
            ${state.clientCouriers.map(c => `
              <label><input type="checkbox" value="${c.id}" ${(eligible[type] || []).includes(c.id) ? 'checked' : ''}>${esc(c.name)}</label>`).join('')}
          </fieldset>`).join('');
    $('restrictionsDialog').showModal();
  } catch (err) {
    toast(err.message, 'error');
  }
}

function fmtPercent(ratio) {
  return ratio == null ? '—' : `${(ratio * 100).toFixed(1)}%`;
}

function fmtMillis(ms) {
  return ms == null ? '—' : `${Math.round(ms)} ms`;
}

// ================= Company policy (US13) =================
async function openCompanyPolicy(companyId) {
  // a company manager cannot list companies, so their own is named generically
  const company = state.companies.find(c => c.id === companyId);
  if (!company && !hasRole('COMPANY_MANAGER')) return;
  try {
    const policy = await api(`/companies/${companyId}/policy`);
    $('companyPolicyForm').dataset.companyId = companyId;
    $('companyPolicyTitle').textContent = company ? `Política de ${company.name}` : 'Política da sua empresa';
    setPolicyField('cpDuration', 'cpDurationCurrent', policy.configuredMaxUsageDurationMinutes,
      policy.maxUsageDurationMinutes, 'min');
    setPolicyField('cpDeposit', 'cpDepositCurrent', policy.configuredDepositAmount,
      policy.depositAmount, 'EUR');
    setPolicyField('cpOvertimeRate', 'cpOvertimeCurrent', policy.configuredOvertimeRatePerMinute,
      policy.overtimeRatePerMinute, 'EUR/min');
    setPolicyField('cpMaxActive', 'cpMaxActiveCurrent', policy.configuredMaxActiveReservationsPerCourier,
      policy.maxActiveReservationsPerCourier, '');
    $('companyPolicyDialog').showModal();
  } catch (err) {
    toast(err.message, 'error');
  }
}

function setPolicyField(inputId, currentId, configuredValue, effectiveValue, unit) {
  $(inputId).value = configuredValue ?? '';
  const displayedValue = unit ? `${effectiveValue} ${unit}` : effectiveValue;
  $(inputId).placeholder = `Atual: ${displayedValue}`;
  $(currentId).textContent = configuredValue == null
    ? `Em vigor: ${displayedValue} (padrão da plataforma)`
    : `Em vigor: ${displayedValue} (valor da empresa)`;
}

// ================= Courier web app (ECO-48: US08–US12, US15) =================
function loadCourierPolicy() {
  return safeLoad(async () => {
    state.courierPolicy = await api(`/couriers/${encodeURIComponent(session.courierId)}/policy`);
  }, 'regras do estafeta');
}

// The reservation or session the courier has now (at most one, DEC-4)
const courierActive = () =>
  state.reservations.find(r => r.status === 'IN_USE') || state.reservations.find(r => r.status === 'RESERVED');

function depositText() {
  const p = state.courierPolicy;
  if (!p) return '';
  return p.depositRequired
    ? `Ao iniciar a utilização é cobrada uma caução de ${fmtMoney(p.depositAmount)}, devolvida quando entregar a e-bike.`
    : 'A sua empresa não exige caução.';
}

function renderCourierHome() {
  renderCourierRules();
  const box = $('courierCurrent');
  const active = courierActive();
  if (!active) {
    box.innerHTML = `
      <p>Não tem nenhuma reserva nem utilização em curso.</p>
      <div><button class="btn btn-primary" data-view-link="finder">Encontrar uma e-bike</button></div>`;
  } else {
    const bike = state.bikes.find(b => b.id === active.bikeId);
    const what = `<strong>${esc(bike?.serialNumber || `E-bike #${active.bikeId}`)}</strong>`
      + (bike ? ` <span class="sub">${esc(bike.model)} · bateria ${bike.batteryLevel}%</span>` : '');
    if (active.status === 'RESERVED') {
      box.innerHTML = `
        <div><span class="badge badge-warning">Reservada</span> ${what}</div>
        <p>Hub de recolha: <strong>${esc(hubName(active.startHubId))}</strong></p>
        <p class="countdown">Tem <strong id="holdCountdown" data-until="${esc(active.holdExpiresAt || '')}">—</strong>
          para iniciar a utilização no hub; depois a reserva expira e a e-bike fica livre.</p>
        <p class="sub">${esc(depositText())}</p>
        <div class="button-row">
          <button class="btn btn-primary" data-courier-start="${active.id}">Iniciar utilização</button>
          <button class="btn btn-danger" data-courier-cancel="${active.id}">Cancelar reserva</button>
        </div>`;
    } else {
      const limit = usageLimit(active);
      box.innerHTML = `
        <div><span class="badge badge-info">Em utilização</span> ${what}</div>
        <p>Desde ${fmtDateTime(active.actualStart)} · <strong id="usageElapsed" data-since="${esc(active.actualStart)}">—</strong></p>
        ${limit ? `<p class="sub">Devolva até <strong>${fmtDateTime(limit.toISOString())}</strong>; depois disso aplica-se
          uma penalização de ${fmtMoney(state.courierPolicy.overtimeRatePerMinute)} por minuto.</p>` : ''}
        <div class="button-row">
          <button class="btn btn-primary" data-courier-return="${active.bikeId}">Devolver num hub</button>
        </div>`;
    }
  }
  renderCourierReservations();
  startCountdown();
}

// US13/US16: when the usage limit ends; past it the overtime penalty applies
function usageLimit(use) {
  const p = state.courierPolicy;
  if (!p || !use.actualStart) return null;
  return new Date(new Date(use.actualStart).getTime() + p.maxUsageDurationMinutes * 60000);
}

function renderCourierRules() {
  const p = state.courierPolicy;
  if (!p) return;
  $('courierRules').innerHTML = `
    <div class="stat"><span class="stat-label">Bateria mínima</span><span class="stat-value">${p.minBatteryLevel}%</span></div>
    <div class="stat"><span class="stat-label">Caução</span><span class="stat-value">${p.depositRequired ? fmtMoney(p.depositAmount) : '—'}</span></div>
    <div class="stat"><span class="stat-label">Duração máxima</span><span class="stat-value">${fmtMinutes(p.maxUsageDurationMinutes)}</span></div>
    <div class="stat"><span class="stat-label">Penalização</span><span class="stat-value">${fmtMoney(p.overtimeRatePerMinute)}/min</span></div>
    <div class="stat"><span class="stat-label">Reserva válida</span><span class="stat-value">${p.holdDurationMinutes} min</span></div>`;
  $('finderPolicyNote').textContent = `Só aparecem e-bikes com bateria de pelo menos ${p.minBatteryLevel}% `
    + 'que a sua empresa autoriza.';
}

function renderCourierReservations() {
  const tbody = $('courierReservationsBody');
  const recent = state.reservations.slice(0, 5);
  if (!recent.length) return setEmpty(tbody, 4, 'Ainda não fez nenhuma reserva.');
  tbody.innerHTML = recent.map(r => {
    const st = RESERVATION_STATUS[r.status] || { label: r.status, cls: '' };
    const bike = state.bikes.find(b => b.id === r.bikeId);
    return `<tr>
      <td>#${r.id}</td>
      <td>${esc(bike?.serialNumber || `E-bike #${r.bikeId}`)}</td>
      <td>${fmtDateTime(r.actualStart || r.plannedStart)}</td>
      <td><span class="badge ${st.cls}">${st.label}</span></td>
    </tr>`;
  }).join('');
}

// Ticks the hold countdown (US09) and the usage time once a second
function startCountdown() {
  clearInterval(countdownTimer);
  countdownTimer = null;
  const tick = () => {
    const hold = $('holdCountdown');
    const elapsed = $('usageElapsed');
    if (hold && hold.isConnected && hold.dataset.until) {
      const left = new Date(hold.dataset.until) - new Date();
      if (left <= 0) {
        hold.textContent = '0:00';
        clearInterval(countdownTimer);
        countdownTimer = null;
        // the server expires holds periodically; refresh shortly after to show it
        setTimeout(() => { if (session) refreshAll(); }, 5000);
        return;
      }
      hold.textContent = fmtClock(left);
    }
    if (elapsed && elapsed.isConnected) {
      elapsed.textContent = `${fmtClock(new Date() - new Date(elapsed.dataset.since))} de utilização`;
    }
  };
  if ($('holdCountdown') || $('usageElapsed')) {
    tick();
    countdownTimer = setInterval(tick, 1000);
  }
}

// BR8/US15: a refused deposit means the session did not start
function courierError(err) {
  if (/deposit/i.test(err.message)) {
    return 'O pagamento da caução foi recusado, por isso a utilização não foi iniciada. Consulte o histórico de cobranças.';
  }
  return err.message;
}

async function courierAction(fn, nextView) {
  try {
    await fn();
    await refreshAll();
    if (nextView) showView(nextView);
  } catch (err) {
    toast(courierError(err), 'error');
    await refreshAll();
  }
}

async function courierReserve(bikeId, serial) {
  await courierAction(async () => {
    const r = await api('/reservations', {
      method: 'POST', body: JSON.stringify({ courierId: session.courierId, bikeId })
    });
    const minutes = r.holdExpiresAt ? Math.max(1, Math.round((new Date(r.holdExpiresAt) - new Date()) / 60000)) : null;
    toast(`E-bike ${serial} reservada${minutes ? ` durante ${minutes} min` : ''}.`, 'success');
  }, 'courier');
}

async function courierUseNow(bikeId, serial) {
  const ok = await askConfirm('Usar agora', `Iniciar já a utilização da e-bike ${serial}? ${depositText()}`, 'Iniciar');
  if (!ok) return;
  await courierAction(async () => {
    await api('/reservations/immediate', {
      method: 'POST', body: JSON.stringify({ courierId: session.courierId, bikeId })
    });
    toast(`Utilização da e-bike ${serial} iniciada. A e-bike está desbloqueada.`, 'success');
  }, 'courier');
}

function setupCourier() {
  $('courierCurrent').addEventListener('click', async (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    if (btn.dataset.courierStart) {
      const ok = await askConfirm('Iniciar utilização', `Está no hub junto da e-bike? ${depositText()}`, 'Iniciar');
      if (!ok) return;
      await courierAction(async () => {
        await api(`/reservations/${btn.dataset.courierStart}/start?courierId=${encodeURIComponent(session.courierId)}`,
          { method: 'POST' });
        toast('Utilização iniciada. A e-bike está desbloqueada.', 'success');
      });
    } else if (btn.dataset.courierCancel) {
      const ok = await askConfirm('Cancelar reserva', 'Cancelar a reserva? A e-bike fica livre para outros estafetas.', 'Cancelar reserva');
      if (!ok) return;
      await courierAction(async () => {
        await api(`/reservations/${btn.dataset.courierCancel}/cancel`, { method: 'POST' });
        toast('Reserva cancelada.', 'success');
      });
    } else if (btn.dataset.courierReturn) {
      openReturn(Number(btn.dataset.courierReturn));
    }
  });
}

// ================= Administration: accounts and roles (ECO-49: US14) =================
function loadUsers() {
  return safeLoad(async () => { state.users = await api('/admin/users'); }, 'utilizadores');
}

function renderUsers() {
  if (!can('users')) return;
  fillSelect('userCourier', state.couriers.map(c =>
    `<option value="${c.id}">${esc(c.name)} · ${esc(companyName(c.companyId))}</option>`).join(''));
  fillSelect('userCompany', state.companies.map(c => `<option value="${c.id}">${esc(c.name)}</option>`).join(''));
  const tbody = $('usersTableBody');
  if (!state.users.length) return setEmpty(tbody, 5, 'Sem contas.');
  tbody.innerHTML = state.users.map(u => {
    const link = u.courierId != null ? `Estafeta ${esc(courierName(u.courierId))}`
      : u.companyId != null ? `Empresa ${esc(companyName(u.companyId))}` : '—';
    const self = session.mode === 'auth' && u.email === session.email;
    return `<tr>
      <td><strong>${esc(u.email)}</strong>${self ? ' <span class="sub">(a sua conta)</span>' : ''}</td>
      <td>${esc(ROLE_LABEL[u.role] || u.role)}</td>
      <td>${link}</td>
      <td><span class="badge ${u.enabled ? 'badge-success' : 'badge-danger'}">${u.enabled ? 'Ativa' : 'Desativada'}</span></td>
      <td class="actions">
        <button class="btn btn-sm" data-user-password="${u.id}" data-email="${esc(u.email)}">Nova palavra-passe</button>
        ${u.enabled
          ? `<button class="btn btn-sm btn-danger" data-user-enable="false" data-id="${u.id}" data-email="${esc(u.email)}">Desativar</button>`
          : `<button class="btn btn-sm" data-user-enable="true" data-id="${u.id}" data-email="${esc(u.email)}">Ativar</button>`}
      </td>
    </tr>`;
  }).join('');
}

function renderUserLinkFields() {
  const role = $('userRoleInput').value;
  $('userCourierField').classList.toggle('hidden', role !== 'COURIER');
  $('userCompanyField').classList.toggle('hidden', role !== 'COMPANY_MANAGER');
}

function setupUsers() {
  $('userRoleInput').addEventListener('change', renderUserLinkFields);
  renderUserLinkFields();

  handleForm('createUserForm', async () => {
    const role = $('userRoleInput').value;
    const payload = {
      email: $('userEmailInput').value.trim(),
      password: $('userPassword').value,
      role,
      courierId: role === 'COURIER' ? integerOrNull($('userCourier').value) : null,
      companyId: role === 'COMPANY_MANAGER' ? integerOrNull($('userCompany').value) : null
    };
    if (role === 'COURIER' && payload.courierId == null) throw new Error('Escolha o estafeta desta conta.');
    if (role === 'COMPANY_MANAGER' && payload.companyId == null) throw new Error('Escolha a empresa desta conta.');
    const account = await api('/admin/users', { method: 'POST', body: JSON.stringify(payload) });
    toast(`Conta ${account.email} criada (${ROLE_LABEL[account.role]}).`, 'success');
    $('userFormCard').classList.add('hidden');
  });
  $('createUserForm').addEventListener('reset', () => setTimeout(renderUserLinkFields));

  $('usersTableBody').addEventListener('click', async (e) => {
    const btn = e.target.closest('button');
    if (!btn) return;
    if (btn.dataset.userPassword) {
      const password = await askText(`Nova palavra-passe para ${btn.dataset.email}`, 'Palavra-passe', 'password');
      if (!password) return;
      runAction(async () => {
        await api(`/admin/users/${btn.dataset.userPassword}`, { method: 'PATCH', body: JSON.stringify({ password }) });
        toast('Palavra-passe alterada.', 'success');
      });
    } else if (btn.dataset.userEnable) {
      const enable = btn.dataset.userEnable === 'true';
      if (!enable && !await askConfirm('Desativar conta',
        `Desativar a conta ${btn.dataset.email}? A pessoa deixa de conseguir entrar.`, 'Desativar')) return;
      runAction(async () => {
        await api(`/admin/users/${btn.dataset.id}`, { method: 'PATCH', body: JSON.stringify({ enabled: enable }) });
        toast(enable ? 'Conta ativada.' : 'Conta desativada.', 'success');
      });
    }
  });
}

// ================= Edit dialogs =================
function openReturn(bikeId) {
  $('returnForm').reset();
  $('returnForm').dataset.bikeId = bikeId;
  $('returnHub').innerHTML = '<option value="">Selecione…</option>' + state.hubs.map(h => {
    const full = h.availableCapacity <= 0;
    return `<option value="${h.id}" ${full ? 'disabled' : ''}>${esc(h.name)} (${h.currentBikes}/${h.capacity}${full ? ', cheio' : ''})</option>`;
  }).join('');
  $('returnBattery').value = state.bikes.find(b => b.id === bikeId)?.batteryLevel ?? '';
  $('returnDialog').showModal();
}

function openBikeEdit(id) {
  const b = state.bikes.find(x => x.id === id);
  if (!b) return;
  $('bikeEditForm').dataset.id = id;
  $('beModel').value = b.model;
  $('beCargo').value = b.cargoCapacityKg;
  $('beBattery').value = b.batteryLevel;
  const select = $('beHub');
  select.innerHTML = state.hubs.map(h =>
    `<option value="${h.id}" ${h.id === b.hubId ? 'selected' : ''}>${esc(h.name)} (${h.currentBikes}/${h.capacity})</option>`).join('');
  if (b.status === 'IN_USE' || b.hubId == null) {
    select.insertAdjacentHTML('afterbegin', '<option value="" selected>Fora de um hub</option>');
    select.disabled = b.status === 'IN_USE';
  } else {
    select.disabled = false;
  }
  $('bikeEditDialog').showModal();
}

function openHubEdit(id) {
  const h = state.hubs.find(x => x.id === id);
  if (!h) return;
  $('hubEditForm').dataset.id = id;
  $('heName').value = h.name;
  $('heAddress').value = h.address;
  $('heCapacity').value = h.capacity;
  $('heRadius').value = h.boundaryRadiusMeters;
  $('heLat').value = '';
  $('heLon').value = '';
  $('hubEditDialog').showModal();
}

// Yes/no dialog; resolves to true when confirmed.
function askConfirm(title, message, okLabel = 'Confirmar') {
  const dialog = $('confirmDialog');
  $('confirmTitle').textContent = title;
  $('confirmMessage').textContent = message;
  $('confirmOk').textContent = okLabel;
  return new Promise(resolve => {
    dialog.addEventListener('close', () => resolve(dialog.returnValue === 'ok'), { once: true });
    dialog.returnValue = 'cancel';
    dialog.showModal();
  });
}

// Small reusable "type a value" dialog; resolves to the text, or null if cancelled.
function askText(title, label, type = 'text') {
  const dialog = $('promptDialog');
  $('promptTitle').textContent = title;
  $('promptLabel').textContent = label;
  $('promptInput').type = type;
  $('promptInput').value = '';
  return new Promise(resolve => {
    dialog.addEventListener('close', () => {
      resolve(dialog.returnValue === 'ok' ? $('promptInput').value.trim() : null);
    }, { once: true });
    dialog.returnValue = 'cancel';
    dialog.showModal();
  });
}

// ================= Utilities =================
let toastTimer = null;
function toast(message, type = 'info') {
  const el = $('toast');
  el.textContent = message;
  el.className = `toast ${type}`;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.className = 'toast hidden'; }, 4000);
}

function setEmpty(tbody, cols, text) {
  tbody.innerHTML = `<tr><td colspan="${cols}" class="empty">${text}</td></tr>`;
}

function fmtTime(iso) {
  return iso ? new Date(iso).toLocaleTimeString('pt-PT', { hour: '2-digit', minute: '2-digit' }) : '—';
}

function fmtDateTime(iso) {
  return iso ? new Date(iso).toLocaleString('pt-PT', { dateStyle: 'short', timeStyle: 'short' }) : '—';
}

// m:ss, or h:mm:ss past an hour
function fmtClock(ms) {
  const total = Math.max(0, Math.floor(ms / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = String(total % 60).padStart(2, '0');
  return h ? `${h}:${String(m).padStart(2, '0')}:${s}` : `${m}:${s}`;
}

function fmtMinutes(minutes) {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  if (!h) return `${m} min`;
  return m ? `${h} h ${m} min` : `${h} h`;
}

function numOrNull(v) {
  const n = parseFloat(v);
  return Number.isNaN(n) ? null : n;
}

function integerOrNull(v) {
  const n = parseInt(v, 10);
  return Number.isNaN(n) ? null : n;
}

function esc(str) {
  if (str === null || str === undefined) return '';
  return String(str)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#039;');
}
