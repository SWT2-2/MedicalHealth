UPDATE permission_definition
SET permission_name = CASE
        WHEN permission_name REGEXP '[À-ÿ]' THEN CONVERT(CAST(CONVERT(permission_name USING latin1) AS BINARY) USING utf8mb4)
        ELSE permission_name
    END,
    description = CASE
        WHEN description REGEXP '[À-ÿ]' THEN CONVERT(CAST(CONVERT(description USING latin1) AS BINARY) USING utf8mb4)
        ELSE description
    END,
    updated_at = NOW(6),
    updated_by = 'system'
WHERE permission_name REGEXP '[À-ÿ]'
   OR description REGEXP '[À-ÿ]';
