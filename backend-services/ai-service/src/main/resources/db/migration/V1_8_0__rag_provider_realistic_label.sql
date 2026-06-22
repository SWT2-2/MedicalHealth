UPDATE vector_index_metadata
SET provider = 'LOCAL_DETERMINISTIC',
    description = 'Local deterministic embedding index seeded for outpatient RAG retrieval.'
WHERE provider = 'MOCK';
