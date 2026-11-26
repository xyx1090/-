import {staffIdentityText, staffPage, webRequest} from './web-session.js';

const form = document.getElementById('staff-login');
const feedback = document.getElementById('login-error');
const submit = form.querySelector('button[type="submit"]');
const loginPassword = form.elements.password;
const passwordToggle = document.getElementById('staff-password-toggle');
const enter = me => location.replace('/web/management.html#' + staffPage(me));
const demo = document.getElementById('staff-demo');
const demoForm = document.getElementById('staff-demo-unlock');
const demoList = document.getElementById('staff-demo-list');
const demoError = document.getElementById('staff-demo-error');
const demoHint = document.getElementById('staff-demo-hint');
const demoPassword = document.getElementById('staff-demo-password');
const demoPath = '/auth/web/demo-accounts';
const localDemo = location.protocol === 'http:' && ['127.0.0.1','localhost','[::1]'].includes(location.hostname);
const localDemoPassword = 'DentalBooking123!';

passwordToggle.addEventListener('click', () => {
  const show = loginPassword.type === 'password';
  loginPassword.type = show ? 'text' : 'password';
  passwordToggle.setAttribute('aria-pressed', String(show));
  passwordToggle.textContent = show ? '隐藏密码' : '显示密码';
});

function renderDemoAccounts(accounts, password = '') {
  const rows = accounts.map(account => {
    const row = document.createElement('li');
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'staff-demo-account';
    const name = document.createElement('strong');
    name.textContent = staffIdentityText(account.label,account.name);
    const username = document.createElement('code');
    username.textContent = account.username;
    button.append(name, username);
    if (password && !account.passwordMatched) {
      const status = document.createElement('small');
      status.textContent = '使用单独密码';
      button.append(status);
    }
    button.addEventListener('click', () => {
      feedback.hidden = true;
      form.elements.username.value = account.username;
      form.elements.password.value = account.passwordMatched ? password : '';
      if (account.passwordMatched) submit.focus();
      else form.elements.password.focus();
    });
    row.append(button);
    return row;
  });
  demoList.replaceChildren(...rows);
  demoPassword.hidden = !password;
  demoPassword.textContent = password ? '已核对的演示密码：' + password : '';
  demo.hidden = !accounts.length;
}

async function loadDemoAccounts() {
  try {
    const accounts = await webRequest(demoPath);
    renderDemoAccounts(accounts);
    if (localDemo && accounts.length) {
      demoHint.textContent = '本机演示账号初始密码：' + localDemoPassword;
      demoForm.elements.demoPassword.value = localDemoPassword;
    }
  }
  catch { demo.hidden = true; }
}

demoForm.addEventListener('submit', async event => {
  event.preventDefault();
  demoError.hidden = true;
  const button = demoForm.querySelector('button');
  button.disabled = true;
  const password = demoForm.elements.demoPassword.value;
  try {
    renderDemoAccounts(await webRequest(demoPath, 'POST', {password}), password);
    demoForm.reset();
  } catch (error) {
    demoError.textContent = error.message;
    demoError.hidden = false;
  } finally {
    button.disabled = false;
  }
});

form.addEventListener('submit', async event => {
  event.preventDefault();
  feedback.hidden = true;
  submit.disabled = true;
  try {
    const fields = Object.fromEntries(new FormData(form));
    const {me} = await webRequest('/auth/web/login', 'POST', fields);
    enter(me);
  } catch (error) {
    feedback.textContent = error.message;
    feedback.hidden = false;
    submit.disabled = false;
  }
});

if (location.hash !== '#login') {
  webRequest('/auth/web/session').then(({me}) => {
    if (staffPage(me)) enter(me);
    else return loadDemoAccounts();
  }).catch(loadDemoAccounts);
} else loadDemoAccounts();
