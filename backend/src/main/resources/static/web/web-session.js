export const staffPage = me => me?.grants.some(grant => !grant.revokedAt && ['CHAIN_ADMIN','CLINIC_MANAGER'].includes(grant.role))
  ? 'dashboard' : me?.doctorId && me.grants.some(grant => !grant.revokedAt && grant.role === 'DOCTOR') ? 'clinical' : '';
export const staffIdentityText = (role,name) => role + ' · ' + (name || '姓名未登记');

export async function webRequest(path, method = 'GET', body) {
  const response = await fetch('/api/v1' + path, {
    method, cache: 'no-store',
    headers: {'Accept':'application/json','X-Dental-Web':'1', ...(body ? {'Content-Type':'application/json'} : {})},
    body: body ? JSON.stringify(body) : undefined
  }).catch(() => {throw new Error('暂时无法连接预约服务，请稍后再试。');});
  if (response.status === 204) return null;
  const data = await response.json().catch(() => null);
  if (!response.ok || !data) {
    const error = new Error(data?.message || data?.error?.message || '暂时无法连接预约服务，请稍后再试。');
    error.status = response.status;
    throw error;
  }
  return data;
}

export async function publicDirectory() {
  const result = await webRequest('/clinics?size=8');
  const locations = result.items.map(row => ({...row, businessHours:row.businessHoursText}));
  const doctorLists = await Promise.all(locations.map(clinic =>
    webRequest('/clinics/' + encodeURIComponent(clinic.id) + '/doctors').then(items =>
      items.map(person => ({...person, name:person.displayName, clinic:clinic.name}))).catch(() => [])));
  const doctors = new Map();
  for (const person of doctorLists.flat()) {
    const prior = doctors.get(person.id);
    if (prior) prior.clinic += '、' + person.clinic;
    else doctors.set(person.id, person);
  }
  return {locations, doctors:[...doctors.values()].slice(0, 9)};
}
