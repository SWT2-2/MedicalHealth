-- Queue numbers were allocated with an unlocked COUNT(*) + 1 and had no uniqueness guard, so two
-- concurrent payments for the same doctor/date could issue the same number. Renumber only rows that
-- already collide (to a far-away range) so the guard below can be added to an existing database.
UPDATE queue_ticket q
JOIN (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY doctor_profile_id, appointment_date, queue_no
               ORDER BY id
           ) AS duplicate_rank
    FROM queue_ticket
) ranked ON ranked.id = q.id
SET q.queue_no = q.queue_no + 100000 + ranked.id
WHERE ranked.duplicate_rank > 1;

ALTER TABLE queue_ticket
    ADD CONSTRAINT uk_queue_ticket_number UNIQUE (doctor_profile_id, appointment_date, queue_no);
