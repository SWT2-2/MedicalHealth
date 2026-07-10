import { RegistrationCardSummary } from '../common/CloudClinicModel';
import { CloudClinicStore } from '../common/CloudClinicStore';

@Entry
@Component
struct WidgetDesign {
  @State summary: RegistrationCardSummary = CloudClinicStore.cardSummary();

  build() {
    Navigation() {
      Scroll() {
        Column({ space: 18 }) {
          this.CardPreview()
          this.CompactPreview()
          this.DesignNote()
        }
        .width('100%')
        .padding({ left: 22, right: 22, top: 24, bottom: 28 })
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F4F8F7')
    }
    .title('挂号卡片设计')
    .mode(NavigationMode.Stack)
  }

  @Builder
  CardPreview() {
    Column({ space: 16 }) {
      Row() {
        Column({ space: 4 }) {
          Text('患者挂号提醒')
            .fontSize(19)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text(`${this.summary.patientName} · ${this.summary.registrationStatus}`)
            .fontSize(12)
            .fontColor('#D7F7F1')
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Column({ space: 0 }) {
          Text(this.summary.queueNo)
            .fontSize(28)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text('候诊号')
            .fontSize(11)
            .fontColor('#D7F7F1')
        }
      }
      .width('100%')

      Text(this.summary.scheduleText)
        .fontSize(29)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FFFFFF')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })

      Row({ space: 10 }) {
        this.CardMetric('挂号费', `${this.summary.pendingFeeCount}`)
        this.CardMetric('通知', `${this.summary.unreadNoticeCount}`)
        this.CardMetric('前方', `${this.summary.queueAheadCount}`)
      }
      .width('100%')
    }
    .width('100%')
    .padding(22)
    .backgroundColor('#102F2D')
    .borderRadius(28)
    .shadow({ radius: 18, color: '#260F2F2D', offsetY: 8 })
  }

  @Builder
  CompactPreview() {
    Row({ space: 12 }) {
      Column({ space: 4 }) {
        Text(this.summary.queueNo)
          .fontSize(24)
          .fontWeight(FontWeight.Bold)
          .fontColor('#0F766E')
        Text('小尺寸卡片')
          .fontSize(12)
          .fontColor('#64748B')
      }
      .width(104)
      .height(84)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .backgroundColor('#FFFFFF')
      .borderRadius(20)

      Column({ space: 6 }) {
        Text(this.summary.scheduleText)
          .fontSize(17)
          .fontWeight(FontWeight.Bold)
          .fontColor('#14202B')
        Text(`前方 ${this.summary.queueAheadCount} 位 · ${this.summary.registrationStatus}`)
          .fontSize(13)
          .fontColor('#64748B')
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
      .padding(16)
      .backgroundColor('#FFFFFF')
      .borderRadius(20)
    }
    .width('100%')
  }

  @Builder
  CardMetric(label: string, value: string) {
    Column({ space: 4 }) {
      Text(value)
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FFFFFF')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
      Text(label)
        .fontSize(11)
        .fontColor('#D7F7F1')
    }
    .layoutWeight(1)
    .height(64)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .backgroundColor('#22FFFFFF')
    .borderRadius(18)
  }

  @Builder
  DesignNote() {
    Column({ space: 10 }) {
      Text('卡片用于把挂号号源、候诊号、挂号费和队列提醒前置到桌面或服务中心。')
        .fontSize(15)
        .lineHeight(23)
        .fontColor('#475569')
      Text('点击卡片后进入患者挂号工作台，继续完成预问诊、号源确认、挂号费支付和候诊查看。')
        .fontSize(15)
        .lineHeight(23)
        .fontColor('#475569')
      Text('FormExtensionAbility 按计划刷新卡片数据；后续可接入通知服务或后台任务更新候诊队列。')
        .fontSize(15)
        .lineHeight(23)
        .fontColor('#475569')
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
  }
}
