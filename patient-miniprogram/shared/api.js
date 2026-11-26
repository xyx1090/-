const {base} = require('./config');
const sessionKey = 'dental-patient:session:' + base;
let session = wx.getStorageSync(sessionKey) || null;

function current() {
  if (session && Date.parse(session.expiresAt) <= Date.now()) saveSession(null);
  return session;
}

function saveSession(value) {
  session = value;
  if (value) wx.setStorageSync(sessionKey, value);
  else wx.removeStorageSync(sessionKey);
}

function request(path, options = {}) {
  const {method = 'GET', data, key, guest = false} = options;
  const identity = guest ? null : current();
  return new Promise((resolve, reject) => {
    wx.request({
      url: base + path, method, data, timeout: 16000,
      header: {
        Accept: 'application/json',
        ...(identity ? {Authorization: 'Bearer ' + identity.token} : {}),
        ...(key ? {'Idempotency-Key': key} : {})
      },
      success({statusCode, data: result}) {
        if (statusCode >= 200 && statusCode < 300) return resolve(result);
        if (statusCode === 401 && identity && identity === session) saveSession(null);
        reject(Object.assign(new Error(result?.message || '请求未完成，请稍后重试。'), {status: statusCode, code: result?.code}));
      },
      fail() { reject(new Error('连接失败，请检查网络或稍后重试。')); }
    });
  });
}

async function signIn(path, data) {
  const response = await request('/auth/' + path, {method: 'POST', data, guest: true});
  saveSession({token: response.accessToken, userId: response.me.userId, expiresAt: response.expiresAt,
    passwordAccount: path.startsWith('patient/')});
}

async function signOut() {
  try {
    if (current()) await request('/auth/session', {method: 'DELETE'});
  } finally {
    saveSession(null);
  }
}

const query = values => Object.entries(values)
  .filter(([, value]) => value !== '' && value != null)
  .map(([key, value]) => encodeURIComponent(key) + '=' + encodeURIComponent(value))
  .join('&');

async function list(path, values = {}) {
  const size = 100;
  const first = await request(path + '?' + query({...values, page: 0, size}));
  const result = [...first.items];
  for (let page = 1; page * size < first.total; page++) {
    const next = await request(path + '?' + query({...values, page, size}));
    result.push(...next.items);
  }
  return result;
}

function randomKey() {
  return new Promise((resolve, reject) => {
    wx.getRandomValues({
      length: 16,
      success({randomValues}) {
        const bytes = new Uint8Array(randomValues);
        bytes[6] = (bytes[6] & 15) | 64;
        bytes[8] = (bytes[8] & 63) | 128;
        const hex = Array.from(bytes, value => value.toString(16).padStart(2, '0')).join('');
        resolve([hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join('-'));
      },
      fail() { reject(new Error('无法生成操作编号，请重新打开小程序。')); }
    });
  });
}

const pendingKey = identity => 'dental-patient:pending:' + base + ':' + identity.userId;
const pending = () => current() ? wx.getStorageSync(pendingKey(current())) || null : null;

async function write(path, method, data, scope) {
  const identity = current();
  if (!identity) throw Object.assign(new Error('请先登录。'), {status: 401});
  const storage = pendingKey(identity);
  if (pending()) throw new Error('有一项操作待确认，请到「我的」查询处理结果。');
  const key = await randomKey();
  if (current() !== identity || pending()) throw new Error('当前操作已中断，请刷新页面。');
  const unresolved = error => !error.status || error.status >= 500 || error.code === 'OPERATION_IN_PROGRESS';
  wx.setStorageSync(storage, {key, scope, time: Date.now()});
  try {
    let result;
    try {
      result = await request(path, {method, data, key});
    } catch (error) {
      if (!unresolved(error) || current() !== identity) throw error;
      result = await request(path, {method, data, key});
    }
    wx.removeStorageSync(storage);
    return result;
  } catch (error) {
    if (!unresolved(error) && current() === identity) wx.removeStorageSync(storage);
    throw error;
  }
}

async function checkPending() {
  const identity = current();
  const operation = pending();
  if (!operation) return null;
  const result = await request('/operations/' + operation.key + '?' + query({scope: operation.scope}));
  if (result.state === 'COMMITTED' || Date.now() - operation.time > 60000) wx.removeStorageSync(pendingKey(identity));
  return result.state;
}

module.exports = {current, request, query, list, signIn, signOut, write, pending, checkPending};
