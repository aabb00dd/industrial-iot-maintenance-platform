insert into equipment (id, name, machine_type, production_line, location, installed_on) values
 ('CNC-101','CNC Milling Center','CNC','Line A','North Hall · Bay 01','2021-08-16'),
 ('PRS-204','Hydraulic Press','PRESS','Line B','South Hall · Bay 04','2020-03-12'),
 ('PMP-302','Coolant Circulation Pump','PUMP','Line A','North Hall · Utility','2022-10-04'),
 ('CVY-407','Assembly Conveyor','CONVEYOR','Line C','East Hall · Bay 07','2023-01-19'),
 ('RBT-512','Robotic Welding Cell','ROBOT','Line B','South Hall · Bay 12','2022-06-08'),
 ('CNC-108','CNC Turning Station','CNC','Line A','North Hall · Bay 08','2023-11-10'),
 ('PMP-309','Hydraulic Feed Pump','PUMP','Line C','East Hall · Utility','2021-09-10'),
 ('CVY-410','Packaging Conveyor','CONVEYOR','Line C','East Hall · Bay 10','2024-01-15') on conflict (id) do nothing;
