let storage = new LocalStorage();

@Entry(storage)
@Component
struct ClinicCardWidget {
  @LocalStorageProp('patientName') patientName: string = '王明';
  @LocalStorageProp('scheduleText') scheduleText: string = '呼吸内科 今日 09:30';
  @LocalStorageProp('queueNo') queueNo: string = 'A017';
  @LocalStorageProp('pendingFeeCount') pendingFeeCount: number = 1;
  @LocalStorageProp('unreadNoticeCount') unreadNoticeCount: number = 2;
  @LocalStorageProp('registrationStatus') registrationStatus: string = '挂号费待支付';
  @LocalStorageProp('queueAheadCount') queueAheadCount: number = 3;

  build() {
    Column({ space: 12 }) {
      Row() {
        Column({ space: 2 }) {
          Text('患者挂号提醒')
            .fontSize(16)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text(this.patientName)
            .fontSize(11)
            .fontColor('#D7F7F1')
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Column({ space: 0 }) {
          Text(this.queueNo)
            .fontSize(24)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text('候诊号')
            .fontSize(10)
            .fontColor('#D7F7F1')
        }
        .alignItems(HorizontalAlign.Center)
      }
      .width('100%')

      Column({ space: 4 }) {
        Text(this.scheduleText)
          .fontSize(23)
          .fontWeight(FontWeight.Bold)
          .fontColor('#FFFFFF')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        Text(`${this.registrationStatus} · 前方 ${this.queueAheadCount} 位`)
          .fontSize(12)
          .fontColor('#D7F7F1')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .width('100%')
      .alignItems(HorizontalAlign.Start)

      Row({ space: 8 }) {
        this.WidgetMetric('挂号费', `${this.pendingFeeCount}`)
        this.WidgetMetric('通知', `${this.unreadNoticeCount}`)
        this.WidgetMetric('前方', `${this.queueAheadCount}`)
      }
      .width('100%')
    }
    .width('100%')
    .height('100%')
    .padding(18)
    .backgroundColor('#102F2D')
  }

  @Builder
  WidgetMetric(label: string, value: string) {
    Column({ space: 2 }) {
      Text(value)
        .fontSize(17)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FFFFFF')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
      Text(label)
        .fontSize(10)
        .fontColor('#D7F7F1')
    }
    .layoutWeight(1)
    .height(54)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .backgroundColor('#22FFFFFF')
    .borderRadius(14)
  }
}
