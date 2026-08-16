-- Each service owns its own schema; nothing reaches across.
create database orderflow_orders owner orderflow;
create database orderflow_inventory owner orderflow;
