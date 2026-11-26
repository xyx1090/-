const simulatorUsesLocalApi = true;
const isSimulator = wx.getDeviceInfo().platform === 'devtools';
const isDevelopment = wx.getAccountInfoSync().miniProgram.envVersion === 'develop';

module.exports = {
  base: simulatorUsesLocalApi && isSimulator && isDevelopment
    ? 'http://127.0.0.1:8080/api/v1'
    : 'https://myxueyuxiang.cn/api/v1'
};
