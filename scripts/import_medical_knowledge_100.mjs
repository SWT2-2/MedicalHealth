#!/usr/bin/env node

import { readFile } from 'node:fs/promises'
import path from 'node:path'

const baseUrl = process.env.BASE_URL || 'http://localhost:8080'
const token = process.env.TOKEN

if (!token) {
  console.error('TOKEN is required')
  process.exit(1)
}

const filePath = path.resolve('deliverables/knowledge/medical_knowledge_100_import.jsonl')

async function requestJson(method, url, body) {
  const response = await fetch(url, {
    method,
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify(body),
  })
  const text = await response.text()
  let payload
  try {
    payload = text ? JSON.parse(text) : null
  } catch {
    payload = { raw: text }
  }
  if (!response.ok) {
    throw new Error(`${response.status} ${response.statusText}: ${text}`)
  }
  return payload
}

async function main() {
  const text = await readFile(filePath, 'utf8')
  const records = text
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean)
    .map((line) => JSON.parse(line))

  for (const record of records) {
    const created = await requestJson('POST', `${baseUrl}/api/ai/knowledge/documents`, record)
    const documentId = created?.data?.id
    if (!documentId) {
      throw new Error(`missing documentId for ${record.title}`)
    }
    const job = await requestJson('POST', `${baseUrl}/api/ai/knowledge/documents/${documentId}/embedding-jobs`, {})
    const jobNo = job?.data?.jobNo
    if (!jobNo) {
      throw new Error(`missing jobNo for ${record.title}`)
    }
    const executed = await requestJson('POST', `${baseUrl}/api/ai/knowledge/embedding-jobs/${jobNo}/execute`, {})
    const indexVersion = executed?.data?.indexVersion
    if (indexVersion) {
      await requestJson('PUT', `${baseUrl}/api/ai/knowledge/vector-indexes/${indexVersion}/enabled?enabled=true`, {})
      await requestJson('POST', `${baseUrl}/api/ai/knowledge/vector-indexes/${indexVersion}/activate`, {})
    }
    console.log(`Imported ${record.sourceKey} -> document ${documentId}`)
  }
}

main().catch((error) => {
  console.error(error)
  process.exit(1)
})
