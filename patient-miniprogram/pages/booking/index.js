const api = require('../../shared/api');
const {appointment, bounds, clock, day, plusDays, yuan, viewError} = require('../../shared/display');

Page({
  data: {
    clinics: [], services: [], doctors: [], slots: [],
    clinicIndex: -1, serviceIndex: -1, doctorIndex: -1, slotId: '',
    date: '', minDate: '', original: null, reason: '', error: '', busy: false, loading: true
  },
  async onLoad({originalId} = {}) {
    this.originalId = originalId;
    this.setData({minDate: day()});
    await this.initialize();
  },
  async initialize() {
    this.setData({error: '', loading: true});
    try {
      const draft = getApp().resumeBooking;
      getApp().resumeBooking = '';
      const [clinics, original] = await Promise.all([
        api.list('/clinics'), this.originalId ? api.request('/appointments/' + this.originalId).then(appointment) : null
      ]);
      if (original?.appointmentKind === 'SURGERY') throw new Error('请联系就诊门店更改手术时间。');
      if (original && !original.canChange) throw new Error('当前预约无法改约，请返回查看预约状态。');
      this.setData({clinics, original, reason: draft?.reason || ''});
      const preset = draft || original;
      const index = clinics.findIndex(item => item.id === preset?.clinicId);
      if (index >= 0) await this.selectClinic(index, preset);
    } catch (error) {
      this.setData({error: viewError(error)});
    } finally { this.setData({loading: false}); }
  },
  onClinic(event) { return this.selectClinic(Number(event.detail.value)); },
  async selectClinic(clinicIndex, preset = {}) {
    const revision = this.revision = (this.revision || 0) + 1;
    this.setData({clinicIndex, services: [], doctors: [], slots: [], serviceIndex: -1, doctorIndex: -1,
      slotId: '', date: '', error: '', loading: true});
    const root = '/clinics/' + this.data.clinics[clinicIndex].id;
    try {
      const services = await api.list(root + '/services');
      if (revision !== this.revision) return;
      const serviceIndex = services.findIndex(row => row.id === preset.serviceId);
      this.setData({services: services.map(row => ({...row, price: yuan(row.referencePrice)}))});
      if (serviceIndex >= 0) await this.selectService(serviceIndex, preset);
    } catch (error) { if (revision === this.revision) this.setData({error: viewError(error)}); }
    finally { if (revision === this.revision) this.setData({loading: false}); }
  },
  onService(event) {
    return this.selectService(Number(event.detail.value), {doctorId: this.data.doctors[this.data.doctorIndex]?.id});
  },
  retryDoctors() { return this.selectService(this.data.serviceIndex); },
  async selectService(serviceIndex, preset = {}) {
    const revision = this.revision = (this.revision || 0) + 1;
    const clinic = this.data.clinics[this.data.clinicIndex];
    const service = this.data.services[serviceIndex];
    this.setData({serviceIndex, doctors: [], slots: [], doctorIndex: -1, slotId: '', date: '', error: '', loading: true});
    try {
      const doctors = await api.request('/clinics/' + clinic.id + '/doctors?' + api.query({serviceId: service.id}));
      if (revision !== this.revision) return;
      const doctorIndex = doctors.findIndex(row => row.id === preset.doctorId);
      this.setData({doctors, doctorIndex});
      if (doctorIndex >= 0) await this.slots(preset.date || '', preset.slotId);
    } catch (error) { if (revision === this.revision) this.setData({error: viewError(error)}); }
    finally { if (revision === this.revision) this.setData({loading: false}); }
  },
  onDoctor(event) {
    this.setData({doctorIndex: Number(event.detail.value)});
    return this.slots('');
  },
  onDate(event) { return this.slots(event.detail.value); },
  reloadSlots() { return this.slots(this.data.date); },
  async slots(date, previousSelection) {
    const revision = this.revision = (this.revision || 0) + 1;
    const {clinics, clinicIndex, doctors, doctorIndex, services, serviceIndex} = this.data;
    const doctorId = doctors[doctorIndex]?.id;
    const serviceId = services[serviceIndex]?.id;
    if (!doctorId || !serviceId) return;
    this.setData({date: date || day(), slots: [], slotId: '', error: '', loading: true});
    const path = '/clinics/' + clinics[clinicIndex].id + '/slots';
    try {
      if (!date) {
        const {items} = await api.request(path + '?' + api.query({
          doctorId, serviceId, from: new Date().toISOString(), to: bounds(plusDays(day(), 29)).to, size: 1
        }));
        date = items.length ? day(items[0].startAt) : day();
      }
      if (revision !== this.revision) return;
      const available = await api.list(path, {doctorId, serviceId, ...bounds(date)});
      if (revision !== this.revision) return;
      const slots = available.map(slot => ({...slot, text: clock(slot.startAt) + '–' + clock(slot.endAt)}));
      this.setData({date, slots, slotId: slots.some(slot => slot.id === previousSelection) ? previousSelection : ''});
    } catch (error) { if (revision === this.revision) this.setData({error: viewError(error)}); }
    finally { if (revision === this.revision) this.setData({loading: false}); }
  },
  choose(event) { this.setData({slotId: event.currentTarget.dataset.id}); },
  onReason(event) { this.setData({reason: event.detail.value}); },
  goToProfile() {
    const {clinics, clinicIndex, services, serviceIndex, doctors, doctorIndex, slotId, date, reason} = this.data;
    getApp().resumeBooking = {
      originalId: this.originalId, clinicId: clinics[clinicIndex].id, serviceId: services[serviceIndex].id,
      doctorId: doctors[doctorIndex].id, slotId, date, reason
    };
    wx.switchTab({url: '/pages/profile/index'});
  },
  async submit() {
    const {original, serviceIndex, services, slotId, reason, busy, loading} = this.data;
    if (busy || loading || serviceIndex < 0 || !slotId) return;
    if (original && !reason.trim()) return this.setData({error: '请填写改约原因。'});
    if (!api.current()) return this.goToProfile();
    this.setData({busy: true, error: ''});
    try {
      await api.request('/me/patient');
    } catch (error) {
      this.setData({busy: false});
      if ([401, 404].includes(error.status)) return this.goToProfile();
      return this.setData({error: viewError(error)});
    }
    const serviceId = services[serviceIndex].id;
    try {
      const saved = original
        ? (await api.write('/appointments/' + original.id + '/reschedule', 'POST', {
            targetSlotId: slotId, targetServiceId: serviceId, reason: reason.trim(), expectedVersion: original.version
          }, 'appointment:reschedule:' + original.id)).replacement
        : await api.write('/appointments', 'POST', {slotId, serviceId}, 'appointment:create');
      wx.showToast({title: original ? '改约成功' : '预约成功，请缴纳挂号费', icon: 'none'});
      wx.redirectTo({url: '/pages/detail/index?kind=appointment&id=' + saved.id});
    } catch (error) {
      if (['SLOT_UNAVAILABLE', 'CUTOFF_PASSED'].includes(error.code)) await this.reloadSlots();
      this.setData({error: api.pending() ? '提交结果待确认，请在「我的」查询操作结果。' : viewError(error)});
    } finally { this.setData({busy: false}); }
  }
});
