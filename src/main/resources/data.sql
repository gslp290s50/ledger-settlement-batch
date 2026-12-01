-- Sample ledger for local runs. Entry 1006 has a zero amount and is skipped on purpose.
insert into ledger_entry (id, iban, amount, currency, booking_date, status)
values (1001, 'RO49AAAA1B31007593840000', 1250.00, 'RON', current_date, 'NEW'),
       (1002, 'RO49AAAA1B31007593840001', 89.90, 'RON', current_date, 'NEW'),
       (1003, 'RO49AAAA1B31007593840002', 4300.00, 'RON', current_date, 'NEW'),
       (1004, 'RO49AAAA1B31007593840003', 15.75, 'RON', current_date, 'NEW'),
       (1005, 'RO49AAAA1B31007593840004', 640.00, 'RON', current_date, 'NEW'),
       (1006, 'RO49AAAA1B31007593840005', 0.00, 'RON', current_date, 'NEW')
on conflict (id) do nothing;

select setval(pg_get_serial_sequence('ledger_entry', 'id'),
              (select max(id) from ledger_entry));
