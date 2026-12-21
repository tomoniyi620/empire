-- One-off: switch existing site copy to the "Own your power" solar wording.
-- data.sql uses INSERT IGNORE, so it never overwrites rows that already exist.
-- Run once against the live database. It replaces any edits made in Admin for these fields.

UPDATE site_content SET value = 'Own your power.' WHERE section = 'hero' AND content_key = 'headline';
UPDATE site_content SET value = 'Lower bills. Reliable backup. Clean energy from your own roof. Empire International designs, installs and looks after your system from day one.' WHERE section = 'hero' AND content_key = 'subheadline';
UPDATE site_content SET value = 'Get a free quote' WHERE section = 'hero' AND content_key = 'cta_text';
UPDATE site_content SET value = '' WHERE section = 'hero' AND content_key = 'bg_image';
UPDATE site_content SET value = 'Powering Homes and Businesses with Clean Energy' WHERE section = 'about' AND content_key = 'title';
UPDATE site_content SET value = 'Empire International is a clean energy company helping homes and businesses take control of their power. We design, install and maintain solar and battery systems that lower energy bills, provide dependable backup through outages and reduce carbon emissions.' WHERE section = 'about' AND content_key = 'description';
UPDATE site_content SET value = 'To empower people, businesses, and communities by delivering dependable energy solutions, accessible mobility, and quality shelter.\n\nThrough innovation, strategic investments, and excellence in execution, Empire International develops and delivers essential products, services, and infrastructure that improve quality of life, create economic opportunities, and build lasting value.\n\nOur mission is to make modern living more accessible, sustainable, connected, and prosperous.' WHERE section = 'about' AND content_key = 'mission';
UPDATE site_content SET value = 'To become a leading African and globally recognized enterprise transforming the future of energy, mobility, and shelter.\n\nWe envision a future where every home and business has access to reliable power, every individual has the opportunity to move freely and efficiently, and every community has access to safe, quality, and sustainable places to live and work.\n\nWe aspire to build an integrated ecosystem that drives development, creates opportunities, and leaves a lasting legacy for generations.' WHERE section = 'about' AND content_key = 'vision';
UPDATE site_content SET value = '' WHERE section = 'about' AND content_key = 'image';
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'logo', '', 'IMAGE_URL', 'Logo (icon)');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'logo_full', '', 'IMAGE_URL', 'Full logo');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'emblem', '', 'IMAGE_URL', 'App emblem');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'hero_side', '', 'IMAGE_URL', 'Homepage banner picture');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'portal_promo', '', 'IMAGE_URL', 'Customer portal picture');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'solar_page', '', 'IMAGE_URL', 'Solar Energy page picture');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'qr_get_app', '', 'IMAGE_URL', 'App download QR code');
UPDATE site_content SET value = 'End-to-end clean energy solutions, from first assessment to long-term support' WHERE section = 'services' AND content_key = 'subtitle';
UPDATE site_content SET value = 'Residential Solar' WHERE section = 'services' AND content_key = 'item1_title';
UPDATE site_content SET value = 'Rooftop solar systems sized to your home, so you spend less on power and rely less on the grid.' WHERE section = 'services' AND content_key = 'item1_desc';
UPDATE site_content SET value = 'sun' WHERE section = 'services' AND content_key = 'item1_icon';
UPDATE site_content SET value = 'Commercial Solar' WHERE section = 'services' AND content_key = 'item2_title';
UPDATE site_content SET value = 'Solar installations for offices, shops, schools and factories that cut operating costs and protect against outages.' WHERE section = 'services' AND content_key = 'item2_desc';
UPDATE site_content SET value = 'zap' WHERE section = 'services' AND content_key = 'item2_icon';
UPDATE site_content SET value = 'Battery Storage & Backup' WHERE section = 'services' AND content_key = 'item4_title';
UPDATE site_content SET value = 'Lithium battery and hybrid inverter systems that store solar power and keep you running day and night.' WHERE section = 'services' AND content_key = 'item4_desc';
UPDATE site_content SET value = 'battery' WHERE section = 'services' AND content_key = 'item4_icon';
UPDATE site_content SET value = 'Maintenance & Monitoring' WHERE section = 'services' AND content_key = 'item5_title';
UPDATE site_content SET value = 'Regular servicing, panel cleaning and performance checks to keep your system at peak output.' WHERE section = 'services' AND content_key = 'item5_desc';
UPDATE site_content SET value = 'gauge' WHERE section = 'services' AND content_key = 'item5_icon';
UPDATE site_content SET value = 'Solar Financing' WHERE section = 'services' AND content_key = 'item6_title';
UPDATE site_content SET value = 'Flexible payment packages that let you go solar now and pay over time.' WHERE section = 'services' AND content_key = 'item6_desc';
UPDATE site_content SET value = 'leaf' WHERE section = 'services' AND content_key = 'item6_icon';
UPDATE site_content SET value = 'Ready to switch to solar? Book a free site assessment today.' WHERE section = 'contact' AND content_key = 'subtitle';
UPDATE site_content SET value = 'Own your power.' WHERE section = 'footer' AND content_key = 'tagline';

-- Construction and Automobile pages (editable in Admin → Content). An emptied value makes the page show its built-in text.
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'eyebrow', 'Empire Construction', 'TEXT', 'Construction: Small heading');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'title', 'Built right,', 'TEXT', 'Construction: Headline');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'title_highlight', 'built to last.', 'TEXT', 'Construction: Headline (gold part)');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'intro', 'Empire International delivers building and renovation projects for homes and businesses, from planning to handover.', 'TEXT', 'Construction: Introduction');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'points', 'New builds, Renovations, Solar-ready buildings', 'TEXT', 'Construction: Short points (comma-separated)');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'services_title', 'What we do', 'TEXT', 'Construction: Services heading');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'services_intro', 'One team to plan, build and hand over your project.', 'TEXT', 'Construction: Services introduction');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'service1_title', 'Building projects', 'TEXT', 'Construction: Service 1 title');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'service1_text', 'Homes and commercial buildings, delivered with quality materials and careful workmanship.', 'TEXT', 'Construction: Service 1 text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'service2_title', 'Renovation and finishing', 'TEXT', 'Construction: Service 2 title');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'service2_text', 'Upgrades, extensions and finishing work that bring your property up to standard.', 'TEXT', 'Construction: Service 2 text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'service3_title', 'Solar-ready from the start', 'TEXT', 'Construction: Service 3 title');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'service3_text', 'Plan solar and battery backup into your building while it goes up, with our green energy team.', 'TEXT', 'Construction: Service 3 text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'cta_title', 'Planning a building project?', 'TEXT', 'Construction: Closing heading');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('construction', 'cta_text', 'Tell us about your site and what you want to build. Our team will help you plan the next step.', 'TEXT', 'Construction: Closing text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'eyebrow', 'Empire Automobile', 'TEXT', 'Automobile: Small heading');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'title', 'Cars that', 'TEXT', 'Automobile: Headline');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'title_highlight', 'keep you moving.', 'TEXT', 'Automobile: Headline (gold part)');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'intro', 'Empire International buys and sells quality vehicles and manages cars for owners who want them earning an income.', 'TEXT', 'Automobile: Introduction');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'points', 'Car sales, Fleet management, Monthly payment plans for operators', 'TEXT', 'Automobile: Short points (comma-separated)');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'services_title', 'What we do', 'TEXT', 'Automobile: Services heading');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'services_intro', 'Whether you want to buy a car or put one to work, our team handles the details.', 'TEXT', 'Automobile: Services introduction');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'service1_title', 'Car sales', 'TEXT', 'Automobile: Service 1 title');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'service1_text', 'Choose from vehicles we have sourced and checked, with clear pricing and paperwork.', 'TEXT', 'Automobile: Service 1 text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'service2_title', 'Fleet management for car owners', 'TEXT', 'Automobile: Service 2 title');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'service2_text', 'Hand your car to us. We place it with a trusted operator, collect the monthly payments and pay you after our management fee.', 'TEXT', 'Automobile: Service 2 text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'service3_title', 'Cars for operators', 'TEXT', 'Automobile: Service 3 title');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'service3_text', 'Drivers and transport businesses can run a car from our fleet and pay monthly.', 'TEXT', 'Automobile: Service 3 text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'cta_title', 'Looking for a car, or have one to put to work?', 'TEXT', 'Automobile: Closing heading');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('automobile', 'cta_text', 'Tell us what you need and our automobile team will get back to you.', 'TEXT', 'Automobile: Closing text');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'construction_page', '', 'IMAGE_URL', 'Construction page picture');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('images', 'automobile_page', '', 'IMAGE_URL', 'Automobile page picture');

-- Client Stories: remove the three placeholder reviews (fill real ones in Admin → Site Settings → Client Stories).
-- Only clears a story whose name is still one of the original placeholders.
UPDATE site_content s
JOIN site_content n
  ON n.section = 'testimonials'
 AND n.content_key = CONCAT(SUBSTRING_INDEX(s.content_key, '_', 1), '_name')
 AND n.value IN ('James Okafor', 'Sarah Mitchell', 'David Adeleke')
SET s.value = ''
WHERE s.section = 'testimonials'
  AND s.content_key REGEXP '^item[0-9]+_(role|text)$';
UPDATE site_content
SET value = ''
WHERE section = 'testimonials'
  AND content_key REGEXP '^item[0-9]+_name$'
  AND value IN ('James Okafor', 'Sarah Mitchell', 'David Adeleke');

-- Current campaign button on the homepage (Admin → Site Settings → Current Campaign).
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('campaign', 'enabled', 'Yes', 'TEXT', 'Campaign: Show the button (Yes/No)');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('campaign', 'button_label', 'Current campaign', 'TEXT', 'Campaign: Button label');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('campaign', 'title', 'Own Your Power', 'TEXT', 'Campaign: Name');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('campaign', 'text', 'Our solar and battery packages, supplied and installed, with one clear price on every package. Download the flier, or share it with family and friends.', 'TEXT', 'Campaign: Short description');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('campaign', 'flier_url', '/portal-docs/Own_Your_Power_Flier_Cash.pdf', 'URL', 'Campaign: Flier to download');
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES ('campaign', 'preview_url', '/portal-docs/Own_Your_Power_Flier_Cash_preview.jpg', 'IMAGE_URL', 'Campaign: Flier preview picture');
