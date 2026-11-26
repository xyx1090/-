import {accounts} from './portal-model.js';

const patientId = username => 'demo-patient:'+username;
const patientKey = id => 'dental.portal.account.v1:'+id;

function patient(id) {
  try {return JSON.parse(localStorage.getItem(patientKey(id)) || 'null');}
  catch {return null;}
}

export function demoAccount(id) {
  return accounts.find(account=>account.id===id) || (id.startsWith('demo-patient:') && patient(id)?.account) || null;
}

async function derive(password, salt) {
  const utf8 = new TextEncoder();
  const key = await crypto.subtle.importKey('raw',utf8.encode(password),'PBKDF2',false,['deriveBits']);
  const hash = await crypto.subtle.deriveBits({name:'PBKDF2',salt:new Uint8Array(salt),iterations:210000,hash:'SHA-256'},key,256);
  return Array.from(new Uint8Array(hash),byte=>byte.toString(16).padStart(2,'0')).join('');
}

export async function authenticateDemo({username,password}) {
  const key = username.trim().toLowerCase();
  const initial = accounts.find(item=>item.username===key&&item.password===password);
  if (initial) return initial;
  const record = patient(patientId(key));
  if (record && record.hash===await derive(password,record.salt)) return record.account;
  throw new Error('账号或密码不正确，请核对测试账号或你注册的演示账号。');
}

