const api = require('./api');
const {queueNumber} = require('./display');

const base = '/me/patient/messages';
const pageSize = 20;
const empty = {items: [], total: 0, unread: 0};
const subscribers = new Set();
const announced = new Set();
let owner, inFlight, timer;
let snapshot = empty;
let foreground = false;

function publish(inbox) {
  snapshot = inbox;
  for (const listener of subscribers) listener(inbox);
  if (!foreground) return;
  const available = message => message.active && !message.read && !announced.has(message.id);
  const active = inbox.items.find(message => message.type==='CALL' && available(message)) || inbox.items.find(available);
  if (!active) return;
  announced.add(active.id);
  const title = active.type==='BILL' ? '有新的治疗费用，请查看我的账单' : `已叫到 ${queueNumber(active.number)} 号，请到诊室`;
  wx.showToast({title, icon: 'none', duration: 4000});
}

function subscribe(listener) {
  subscribers.add(listener);
  listener(owner === api.current() ? snapshot : empty);
  return () => subscribers.delete(listener);
}

function load(page) {
  return api.request(base + '?' + api.query({page, size: pageSize}));
}

function refresh() {
  const identity = api.current();
  if (owner !== identity) {
    owner = identity;
    announced.clear();
    publish(empty);
  }
  if (!identity) return Promise.resolve(empty);
  if (inFlight?.identity === identity) return inFlight.promise;
  const request = {identity};
  inFlight = request;
  request.promise = load(0).then(inbox => {
    if (api.current() === identity) publish(inbox);
    return inbox;
  }).finally(() => {
    if (inFlight === request) inFlight = null;
  });
  return request.promise;
}

function start() {
  if (foreground) return;
  foreground = true;
  const update = () => refresh().catch(() => {});
  update();
  timer = setInterval(update, 12000);
}

function stop() {
  foreground = false;
  clearInterval(timer);
}

async function markRead(id) {
  await api.request(base + '/' + id + '/read', {method: 'PUT'});
  Promise.resolve(inFlight?.promise).catch(() => {}).then(refresh).catch(() => {});
}

module.exports = {load, refresh, subscribe, start, stop, markRead};
