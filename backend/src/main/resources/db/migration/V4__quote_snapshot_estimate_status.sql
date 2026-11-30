UPDATE email_drafts
SET quote_snapshot = jsonb_set(quote_snapshot::jsonb, '{schemaVersion}', '5'::jsonb)::text
WHERE quote_snapshot IS NOT NULL
  AND quote_snapshot::jsonb ->> 'schemaVersion' = '4';
