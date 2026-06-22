#!/usr/bin/env node

import { mkdir, writeFile } from 'node:fs/promises'
import path from 'node:path'

const topics = [
  {
    id: 'cold-flu-sinus',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus common cold, flu, and sinusitis',
    sources: [
      'https://medlineplus.gov/commoncold.html',
      'https://medlineplus.gov/flu.html',
      'https://medlineplus.gov/sinusitis.html',
      'https://medlineplus.gov/ency/patientinstructions/000466.htm',
      'https://medlineplus.gov/ency/patientinstructions/000563.htm',
    ],
    defaultKeywords: ['感冒', '流感', '鼻窦炎'],
    items: [
      { title: '普通感冒居家护理', content: '普通感冒多数可先居家休息、补液和对症处理。' },
      { title: '感冒呼吸困难要就医', content: '感冒若出现呼吸困难、喘憋或快速呼吸，应尽快就医。' },
      { title: '感冒超过一周不缓解', content: '症状超过7到10天仍无改善，建议复诊评估。' },
      { title: '先好转后再加重', content: '先好转后再次发热或咳嗽加重，提示可能有并发症。' },
      { title: '感冒后耳鼻窦不适', content: '感冒后出现耳痛、鼻窦压痛或黄绿分泌物，要考虑继发感染。' },
      { title: '流感起病较急', content: '流感常起病较急，可能伴发热、乏力和咳嗽。' },
      { title: '流感高风险人群', content: '老年人、孕妇和慢病患者感染流感后更容易出现并发症。' },
      { title: '流感样症状组合', content: '发热、咳嗽、肌肉酸痛同时出现且进展快，需考虑流感而不只是普通感冒。' },
      { title: '鼻窦炎常在感冒后出现', content: '鼻窦炎常见于感冒后7到10天不缓解或反而加重时。' },
      { title: '鼻窦炎的典型表现', content: '鼻塞合并面部压痛、头痛和后鼻滴流，提示可能是鼻窦炎。' },
    ],
  },
  {
    id: 'asthma',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus asthma',
    sources: ['https://medlineplus.gov/asthma.html'],
    defaultKeywords: ['哮喘', '喘鸣', '气短'],
    items: [
      { title: '哮喘常见症状', content: '哮喘常见胸闷、咳嗽、气短和喘鸣。' },
      { title: '常见诱发因素', content: '冷空气、烟雾、感染和过敏原都可能诱发哮喘。' },
      { title: '夜间咳嗽提示控制差', content: '夜间或清晨反复咳嗽，也要考虑哮喘控制不佳。' },
      { title: '短效药无效要急诊', content: '急性发作时短效缓解药无效，应按急症处理。' },
      { title: '喘鸣合并说话困难', content: '喘鸣合并说话困难或呼吸费力时，需要及时就医。' },
      { title: '感染后喘息加重', content: '儿童感冒后喘息加重，常见于哮喘急性发作。' },
      { title: '识别个人诱因', content: '哮喘患者应识别个人诱因并尽量回避。' },
      { title: '长期控制药作用', content: '长期控制药用于降低症状和预防发作。' },
      { title: '急性发作风险', content: '急性哮喘发作可能危及生命，不能只靠观察。' },
      { title: '症状反复需调整治疗', content: '症状反复或控制不佳时，需要评估并调整治疗。' },
    ],
  },
  {
    id: 'throat-ear-eye',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus strep throat, ear infections, pink eye, and mono',
    sources: [
      'https://medlineplus.gov/lab-tests/strep-a-test/',
      'https://medlineplus.gov/earinfections.html',
      'https://medlineplus.gov/pinkeye.html',
      'https://medlineplus.gov/ency/article/000591.htm',
      'https://medlineplus.gov/ency/article/001010.htm',
      'https://medlineplus.gov/ency/article/000638.htm',
    ],
    defaultKeywords: ['咽痛', '耳痛', '红眼'],
    items: [
      { title: '剧烈咽痛要警惕', content: '突然剧烈咽痛并伴吞咽痛，要考虑链球菌咽炎。' },
      { title: '咽部感染提示', content: '发热、扁桃体红肿或白点，也支持咽部感染评估。' },
      { title: '儿童抓耳发热', content: '儿童抓耳、发热或夜间烦躁，可能是耳部感染。' },
      { title: '中耳炎的伴随表现', content: '中耳炎可伴听力下降或耳流液。' },
      { title: '红眼多可自限', content: '红眼多数可自限，但视力受影响时要就医。' },
      { title: '畏光和眼痛更危险', content: '红眼合并畏光和眼痛，提示更严重眼病。' },
      { title: '结膜炎传播快', content: '传染性结膜炎很容易传播，需注意手卫生。' },
      { title: '单核细胞增多症表现', content: '单核细胞增多症常见发热、咽痛和淋巴结肿大。' },
      { title: '症状超过数天不缓解', content: '口腔或咽部症状超过5天仍明显，应复诊。' },
      { title: '反复耳感染要评估', content: '反复耳部感染或听力变化，需要进一步评估。' },
    ],
  },
  {
    id: 'allergy-anaphylaxis',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus allergic reactions, food allergy, and anaphylaxis',
    sources: [
      'https://medlineplus.gov/ency/article/000005.htm',
      'https://medlineplus.gov/anaphylaxis.html',
      'https://medlineplus.gov/foodallergy.html',
    ],
    defaultKeywords: ['过敏', '荨麻疹', '过敏性休克'],
    items: [
      { title: '轻度过敏表现', content: '荨麻疹、瘙痒和流涕是常见轻度过敏表现。' },
      { title: '黏膜肿胀', content: '嘴唇、舌头或咽喉肿胀提示严重过敏。' },
      { title: '呼吸道受累', content: '喘鸣和呼吸困难属于过敏急症。' },
      { title: '过敏性休克警示', content: '头晕或晕厥提示可能出现过敏性休克。' },
      { title: '食物过敏常见表现', content: '食物过敏可引起口腔发痒和腹痛。' },
      { title: '过敏加重的组合', content: '皮疹合并呕吐或腹泻时，要警惕过敏反应加重。' },
      { title: '严重过敏史', content: '既往严重过敏史再次暴露后，风险可能更高。' },
      { title: '面部肿胀要重视', content: '面部肿胀不应继续观察等待。' },
      { title: '喉头紧缩感', content: '喉头紧缩感优先考虑气道安全。' },
      { title: '过敏急症处理', content: '过敏急症需要急诊处理，不要只按普通皮疹处理。' },
    ],
  },
  {
    id: 'diarrhea-dehydration',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus diarrhea, gastroenteritis, and dehydration',
    sources: [
      'https://medlineplus.gov/diarrhea.html',
      'https://medlineplus.gov/gastroenteritis.html',
      'https://medlineplus.gov/dehydration.html',
      'https://medlineplus.gov/ency/patientinstructions/000121.htm',
      'https://medlineplus.gov/ency/article/003126.htm',
    ],
    defaultKeywords: ['腹泻', '脱水', '胃肠炎'],
    items: [
      { title: '腹泻关注危险信号', content: '腹泻时要重点关注脱水、便血和持续腹痛。' },
      { title: '成人腹泻持续时间', content: '成人腹泻超过两天不缓解，应联系医生。' },
      { title: '儿童腹泻更早就医', content: '儿童腹泻超过24小时，就需要更早评估。' },
      { title: '脱水的常见表现', content: '口干、尿少和头晕提示脱水。' },
      { title: '黑便血便或脓便', content: '黑便、血便或脓便是警示信号。' },
      { title: '高热和频繁呕吐', content: '高热和频繁呕吐时，不宜只继续观察。' },
      { title: '胃肠炎常见伴随症状', content: '胃肠炎常伴腹痛和恶心。' },
      { title: '旅行后腹泻', content: '旅行后出现腹泻时，要询问旅行史和感染暴露。' },
      { title: '婴幼儿风险更高', content: '婴幼儿腹泻更容易快速导致脱水。' },
      { title: '补液后仍乏力', content: '补液后仍明显乏力或尿量减少，应进一步评估。' },
    ],
  },
  {
    id: 'uti',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus urinary tract infection',
    sources: [
      'https://medlineplus.gov/ency/article/000521.htm',
      'https://medlineplus.gov/ency/patientinstructions/000391.htm',
      'https://medlineplus.gov/ency/patientinstructions/000393.htm',
      'https://medlineplus.gov/ency/article/000483.htm',
    ],
    defaultKeywords: ['尿路感染', '尿痛', '发热'],
    items: [
      { title: '尿路感染常见症状', content: '尿频、尿急和尿痛常见于尿路感染。' },
      { title: '尿液异常提示', content: '尿液浑浊、异味或血尿要考虑感染。' },
      { title: '上行感染警示', content: '腰背痛、寒战和发热提示可能上行到肾脏。' },
      { title: '老年人表现不同', content: '老年人UTI有时主要表现为意识改变。' },
      { title: '反复发作要查原因', content: '反复发作的尿路感染需要评估诱因。' },
      { title: '合并呕吐不能只按膀胱炎看', content: '尿路感染若合并呕吐，不应只按膀胱炎处理。' },
      { title: '治疗后很快复发', content: '治疗后症状很快复发，应尽快复诊。' },
      { title: '儿童UTI的肾盂肾炎信号', content: '儿童UTI若出现发热和侧腰痛，要警惕肾盂肾炎。' },
      { title: '下尿路刺激症状', content: '排尿烧灼感和下腹压痛是常见提示。' },
      { title: '尿痛合并高热', content: '尿痛合并高热时，应尽快就医。' },
    ],
  },
  {
    id: 'headache-migraine-stroke',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus headache, migraine, and stroke',
    sources: [
      'https://medlineplus.gov/headache.html',
      'https://medlineplus.gov/migraine.html',
      'https://medlineplus.gov/stroke.html',
      'https://medlineplus.gov/ischemicstroke.html',
      'https://medlineplus.gov/ency/article/000709.htm',
      'https://medlineplus.gov/ency/article/000726.htm',
    ],
    defaultKeywords: ['头痛', '偏头痛', '卒中'],
    items: [
      { title: '普通头痛诱因', content: '紧张、睡眠不足和压力都可能引发普通头痛。' },
      { title: '突发剧烈头痛', content: '突发剧烈头痛要警惕严重病因。' },
      { title: '头痛伴危险信号', content: '头痛合并颈僵、发热或意识改变时，应急诊评估。' },
      { title: '外伤后头痛', content: '头部外伤后出现头痛，不能忽视。' },
      { title: '偏头痛的典型表现', content: '偏头痛常为搏动性，并伴恶心和畏光。' },
      { title: '偏头痛可能单侧', content: '偏头痛有时只累及头部一侧。' },
      { title: '卒中警报', content: '说话困难、视物异常或失衡，要警惕卒中。' },
      { title: '单侧无力或麻木', content: '单侧无力或麻木属于卒中信号。' },
      { title: '雷击样头痛', content: '雷击样头痛需要立即就医。' },
      { title: '伴随眼耳痛', content: '头痛合并眼痛或耳痛时，需进一步检查。' },
    ],
  },
  {
    id: 'chest-pain-heart-bp',
    scenario: 'TRIAGE',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus heart attack, heart disease, and hypertension',
    sources: [
      'https://medlineplus.gov/ency/article/000063.htm',
      'https://medlineplus.gov/ency/article/000195.htm',
      'https://medlineplus.gov/ency/article/000468.htm',
      'https://medlineplus.gov/ency/article/000491.htm',
      'https://medlineplus.gov/ency/patientinstructions/000775.htm',
      'https://medlineplus.gov/ency/patientinstructions/000593.htm',
    ],
    defaultKeywords: ['胸痛', '心梗', '高血压'],
    items: [
      { title: '压榨感胸痛', content: '压榨感、紧缩感或沉重感胸痛要怀疑心脏急症。' },
      { title: '胸痛放射', content: '胸痛放射到肩、臂、下颌或背部时要警惕。' },
      { title: '心梗伴随症状', content: '冷汗、恶心和头晕可见于心梗。' },
      { title: '女性心梗表现', content: '女性心梗有时更像乏力或消化不良，而不只是典型胸痛。' },
      { title: '胸痛合并呼吸困难', content: '胸痛合并呼吸困难应按急症处理。' },
      { title: '高血压常无症状', content: '高血压常无明显症状，不能靠感觉判断。' },
      { title: '严重高血压表现', content: '严重高血压可出现头痛、呕吐和视物模糊。' },
      { title: '并发症警示', content: '麻木、言语异常可能是高血压并发症或卒中。' },
      { title: '胸痛持续不缓解', content: '胸痛持续不缓解时，应呼叫急救。' },
      { title: '胸痛合并呼吸急促', content: '高血压患者出现胸痛和呼吸急促，应立即评估。' },
    ],
  },
  {
    id: 'back-pain',
    scenario: 'DIAGNOSTIC_ASSIST',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus low back pain, sciatica, and tailbone trauma',
    sources: [
      'https://medlineplus.gov/ency/article/007425.htm',
      'https://medlineplus.gov/ency/article/007422.htm',
      'https://medlineplus.gov/ency/article/000686.htm',
      'https://medlineplus.gov/ency/patientinstructions/000573.htm',
      'https://medlineplus.gov/ency/patientinstructions/000776.htm',
    ],
    defaultKeywords: ['背痛', '腰痛', '坐骨神经痛'],
    items: [
      { title: '外伤后背痛', content: '跌倒或重击后出现背痛，要排除外伤。' },
      { title: '尿路相关背痛', content: '背痛合并尿痛或血尿，可能与泌尿系统问题相关。' },
      { title: '发热性背痛', content: '伴发热的背痛要考虑感染。' },
      { title: '神经受压表现', content: '腿麻、腿弱或放射痛提示神经受压。' },
      { title: '大小便失控', content: '大小便失控是背痛的重要危险信号。' },
      { title: '夜间痛醒', content: '夜间痛醒或平躺更痛的背痛，需要进一步检查。' },
      { title: '坐骨神经痛', content: '沿腿向下放射的疼痛常见于坐骨神经痛。' },
      { title: '局部炎症体征', content: '背部红肿或局部压痛提示炎症。' },
      { title: '活动受限的重度疼痛', content: '严重背痛影响活动时，应及时评估。' },
      { title: '持续数周不缓解', content: '持续数周不缓解的背痛，不应只按拉伤处理。' },
    ],
  },
  {
    id: 'med-safety',
    scenario: 'PRESCRIPTION_REVIEW',
    sourceType: 'CURATED_PUBLIC',
    sourceName: 'MedlinePlus drug safety pages',
    sources: [
      'https://medlineplus.gov/druginfo/meds/a682159.html',
      'https://medlineplus.gov/druginfo/meds/a682018.html',
      'https://medlineplus.gov/druginfo/meds/a610010.html',
      'https://medlineplus.gov/druginfo/meds/a619051.html',
      'https://medlineplus.gov/druginfo/meds/a621053.html',
      'https://medlineplus.gov/druginfo/meds/a624047.html',
      'https://medlineplus.gov/druginfo/meds/a611038.html',
      'https://medlineplus.gov/ency/article/000005.htm',
    ],
    defaultKeywords: ['处方审核', '药物相互作用', '不良反应'],
    items: [
      { title: '先核对过敏史', content: '处方审核前先核对过敏史和既往不良反应。' },
      { title: '检查合并用药', content: '合并用药时要检查相互作用和重复用药。' },
      { title: '抗生素不是万能药', content: '抗生素并不适合所有感冒或咽痛。' },
      { title: '布洛芬复诊信号', content: '布洛芬若疼痛加重或发热超过3天，应复诊。' },
      { title: '止痛药不宜长期自用', content: '非处方止痛药不宜长期连续自行使用。' },
      { title: '免疫抑制药感染信号', content: '免疫抑制药期间出现发热、咽痛或咳嗽，要警惕感染。' },
      { title: '严重药物过敏', content: '面部肿胀、呼吸困难或吞咽困难属于严重药物反应。' },
      { title: '皮疹和黏膜反应', content: '药物引起的皮疹、口腔溃疡或眼刺激需要重视。' },
      { title: '肝肾功能异常', content: '肝肾功能异常时，用药要更谨慎。' },
      { title: '先排除高风险禁忌', content: '高风险过敏和禁忌组合应先排除。' },
    ],
  },
]

const outDir = path.resolve('deliverables/knowledge')
const jsonlPath = path.join(outDir, 'medical_knowledge_100_import.jsonl')
const sourcesPath = path.join(outDir, 'medical_knowledge_100_sources.md')
const seedSqlPath = path.resolve('backend-services/ai-service/src/main/resources/db/migration/V1_3_0__knowledge_rag_seed.sql')
const seedIndexVersion = 'medical-knowledge-100-v1'

function buildRecords() {
  const records = []
  for (const topic of topics) {
    topic.items.forEach((item, index) => {
      records.push({
        title: item.title,
        scenario: topic.scenario,
        sourceType: topic.sourceType,
        sourceKey: `${topic.id}-${String(index + 1).padStart(2, '0')}`,
        versionLabel: 'v1',
        keywords: topic.defaultKeywords,
        content: item.content,
      })
    })
  }
  return records
}

function buildSourcesDoc() {
  const lines = [
    '# Medical Knowledge Sources',
    '',
    'All knowledge snippets below are paraphrased from public NIH/MedlinePlus pages.',
    '',
  ]
  for (const topic of topics) {
    lines.push(`## ${topic.id}`)
    lines.push(`- Scenario: ${topic.scenario}`)
    lines.push(`- Source group: ${topic.sourceName}`)
    for (const source of topic.sources) {
      lines.push(`- ${source}`)
    }
    lines.push('')
  }
  return `${lines.join('\n')}\n`
}

function sql(value) {
  return `'${String(value).replaceAll("'", "''")}'`
}

function documentNo(index) {
  return `KDOCMED${String(index).padStart(6, '0')}`
}

function chunkNo(index) {
  return `KCHKMED${String(index).padStart(6, '0')}`
}

function embeddingJson(index) {
  const first = ((index * 17) % 97) / 100
  const second = ((index * 31) % 89) / 100
  const third = ((index * 43) % 83) / 100
  return JSON.stringify([first, second, third])
}

function buildSeedSql(records) {
  const documentValues = records.map((record, index) => {
    const no = documentNo(index + 1)
    return `(${sql(no)}, ${sql(record.title)}, ${sql(record.scenario)}, ${sql(record.sourceType)}, ${sql(record.sourceKey)},\n` +
      `    ${sql(record.versionLabel)}, 1, ${sql(record.keywords.join(','))},\n` +
      `    ${sql(record.content)}, TRUE, NOW(), NOW(), 0)`
  })
  const chunkValues = records.map((record, index) => {
    const no = documentNo(index + 1)
    return `(${sql(chunkNo(index + 1))}, (SELECT id FROM knowledge_document WHERE document_no = ${sql(no)}), 1, ${sql(record.scenario)},\n` +
      `    ${sql(record.content)},\n` +
      `    ${sql(record.keywords.join(','))}, ${sql(embeddingJson(index + 1))}, ${sql(seedIndexVersion)}, TRUE, NOW(), NOW(), 0)`
  })
  return [
    '-- 100 curated outpatient knowledge snippets for demo RAG initialization.',
    '-- Contents are paraphrased from public NIH/MedlinePlus pages; see deliverables/knowledge/medical_knowledge_100_sources.md.',
    '',
    'INSERT INTO knowledge_document (document_no, title, scenario, source_type, source_key, version_label,',
    '    knowledge_version, keyword_text, content, enabled, created_at, updated_at, version)',
    'VALUES',
    `${documentValues.join(',\n')};`,
    '',
    'INSERT INTO knowledge_chunk (chunk_no, document_id, sequence_no, scenario, content, keyword_text, embedding_json,',
    '    index_version, enabled, created_at, updated_at, version)',
    'VALUES',
    `${chunkValues.join(',\n')};`,
    '',
    'INSERT INTO vector_index_metadata (index_no, index_version, provider, status, chunk_count, active, enabled,',
    '    description, created_at, updated_at, version)',
    'VALUES',
    `('VIDXMEDKNOWLEDGE100V1', ${sql(seedIndexVersion)}, 'LOCAL_DETERMINISTIC', 'READY', ${records.length}, TRUE, TRUE,`,
    "    'Curated 100-snippet outpatient knowledge index. Redis VectorStore provider boundary is represented by provider/indexVersion metadata.',",
    '    NOW(), NOW(), 0);',
    '',
  ].join('\n')
}

async function main() {
  await mkdir(outDir, { recursive: true })
  const records = buildRecords()
  if (records.length !== 100) {
    throw new Error(`expected 100 records, got ${records.length}`)
  }
  await writeFile(jsonlPath, `${records.map((record) => JSON.stringify(record)).join('\n')}\n`, 'utf8')
  await writeFile(sourcesPath, buildSourcesDoc(), 'utf8')
  await writeFile(seedSqlPath, buildSeedSql(records), 'utf8')
  console.log(`Wrote ${records.length} snippets to ${jsonlPath}`)
  console.log(`Wrote source notes to ${sourcesPath}`)
  console.log(`Wrote Flyway seed SQL to ${seedSqlPath}`)
}

main().catch((error) => {
  console.error(error)
  process.exitCode = 1
})
