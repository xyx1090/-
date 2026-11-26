const callMessages = require('./shared/call-messages');

App({
  recordTab: 'appointment',
  resumeBooking: '',
  onShow() { callMessages.start(); },
  onHide() { callMessages.stop(); }
});
