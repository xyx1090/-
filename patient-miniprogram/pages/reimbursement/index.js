const {when, yuan} = require('../../shared/display');

const width = 400;

Page({
  data: {receipt: null, fields: [], canvasHeight: 1, exporting: false, error: ''},
  onLoad() {
    this.getOpenerEventChannel().on('receipt', row => {
      const receipt = {...row, heading: row.demo ? '演示报销单' : '报销单', amountText: yuan(row.amount)};
      const fields = [
        {label: '缴费项目', value: row.title},
        {label: '缴费人', value: row.patientName},
        {label: '门店', value: row.clinicName},
        {label: '缴费时间', value: when(row.paidAt)},
        {label: '开具时间', value: when(row.issuedAt)},
        {label: '凭证编号', value: row.id}
      ];
      this.setData({receipt, fields});
    });
  },
  preview() {
    if (!this.data.receipt || this.data.exporting) return;
    this.setData({exporting: true, error: ''});
    const {receipt, fields} = this.data;
    const ctx = wx.createCanvasContext('receipt-paper', this);
    ctx.setFontSize(16);
    const sections = fields.map(({label,value}) => {
      const lines = [''];
      for (const char of value) {
        const last = lines[lines.length-1];
        if (ctx.measureText(last+char).width > width-52) lines.push(char);
        else lines[lines.length-1] = last+char;
      }
      return {label, lines};
    });
    const height = sections.reduce((length,section) => length+35+section.lines.length*21, 151)+34;
    this.setData({canvasHeight: height}, () => this.draw(ctx, receipt, sections, height));
  },
  draw(ctx, receipt, sections, height) {
    const write = (value, x, y, size, color) => {
      ctx.setFillStyle(color);
      ctx.setFontSize(size);
      ctx.fillText(value, x, y);
    };
    ctx.setFillStyle('#ffffff');
    ctx.fillRect(0, 0, width, height);
    ctx.setFillStyle('#2454d7');
    ctx.fillRect(0, 0, width, 8);
    write(receipt.heading, 26, 55, 27, '#142340');
    write('报销金额  ' + receipt.amountText, 26, 101, 23, '#214397');
    ctx.setFillStyle('#e1eaf5');
    ctx.fillRect(26, 121, width-52, 1);
    let y = 151;
    for (const {label, lines} of sections) {
      write(label, 26, y, 14, '#556683');
      y += 22;
      for (const line of lines) {
        write(line,26,y,16,'#142340');
        y += 21;
      }
      y += 13;
    }
    if (receipt.demo) write('演示缴费凭证',26,height-28,14,'#556683');
    ctx.draw(false, () => {
      wx.canvasToTempFilePath({
        canvasId: 'receipt-paper', width, height, destWidth: width*2, destHeight: height*2, fileType: 'png',
        success: ({tempFilePath}) => wx.previewImage({current: tempFilePath, urls: [tempFilePath]}),
        fail: () => this.setData({error: '生成报销单图片失败，请重试。'}),
        complete: () => this.setData({exporting: false})
      }, this);
    });
  }
});
