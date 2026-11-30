-- Default Super Admin user: username=superadmin, password=Admin@1234!
-- Run this manually after first launch, or set spring.sql.init.mode=always
INSERT INTO users (username, email, password_hash, role, active)
VALUES ('superadmin', 'empireinvestmentsinternational@gmail.com',
        '$2a$12$LQv3c1yqBWVHxkd0LHAkCOYz6TtxMQJqhN8/LewVyMCb7R8LLvF1.', -- Admin@1234!
        'SUPER_ADMIN', true)
ON DUPLICATE KEY UPDATE
  email         = VALUES(email),
  password_hash = VALUES(password_hash),
  role          = VALUES(role),
  active        = VALUES(active);

-- Default site content seed
INSERT IGNORE INTO site_content (section, content_key, value, content_type, label) VALUES
  ('hero', 'headline', 'Empire Investments Int''l', 'TEXT', 'Hero Headline'),
  ('hero', 'subheadline', 'Building Wealth. Creating Legacies. Transforming Communities.', 'TEXT', 'Hero Subheadline'),
  ('hero', 'cta_text', 'Explore Our Services', 'TEXT', 'Hero CTA Button'),
  ('hero', 'bg_image', '/images/hero-bg.jpg', 'IMAGE_URL', 'Hero Background Image'),

  ('about', 'title', 'About Empire Investments', 'TEXT', 'About Title'),
  ('about', 'description', 'Empire Investments Int''l is a premier real estate firm dedicated to transforming properties and building lasting wealth for our clients. With decades of combined experience, our team delivers exceptional results across residential, commercial, and industrial sectors.', 'HTML', 'About Description'),
  ('about', 'mission', 'Our mission is to create sustainable value through strategic real estate projects, innovative development, and unwavering commitment to excellence.', 'TEXT', 'Mission Statement'),
  ('about', 'vision', 'To be the most trusted and impactful real estate firm in the region, leaving a legacy of transformed communities and empowered clients.', 'TEXT', 'Vision Statement'),
  ('about', 'image', '/images/about.jpg', 'IMAGE_URL', 'About Image'),
  ('about', 'years_experience', '15+', 'TEXT', 'Years of Experience'),
  ('about', 'projects_completed', '200+', 'TEXT', 'Projects Completed'),
  ('about', 'happy_clients', '500+', 'TEXT', 'Happy Clients'),
  ('about', 'total_value', '$50M+', 'TEXT', 'Total Portfolio Value'),

  ('services', 'title', 'Our Services', 'TEXT', 'Services Section Title'),
  ('services', 'subtitle', 'Comprehensive real estate solutions tailored to your goals', 'TEXT', 'Services Subtitle'),
  ('services', 'item1_title', 'Real Estate Development', 'TEXT', 'Service 1 Title'),
  ('services', 'item1_desc', 'From land acquisition to construction management, we handle every aspect of real estate development with precision and expertise.', 'TEXT', 'Service 1 Description'),
  ('services', 'item1_icon', 'building', 'TEXT', 'Service 1 Icon'),
  ('services', 'item2_title', 'Property Renovation', 'TEXT', 'Service 2 Title'),
  ('services', 'item2_desc', 'Our renovation specialists transform properties into high-value assets using the latest techniques and premium materials.', 'TEXT', 'Service 2 Description'),
  ('services', 'item2_icon', 'wrench', 'TEXT', 'Service 2 Icon'),
  ('services', 'item4_title', 'Property Management', 'TEXT', 'Service 4 Title'),
  ('services', 'item4_desc', 'Full-service property management ensuring maximum returns and minimal stress for property owners.', 'TEXT', 'Service 4 Description'),
  ('services', 'item4_icon', 'home', 'TEXT', 'Service 4 Icon'),
  ('services', 'item5_title', 'Commercial Leasing', 'TEXT', 'Service 5 Title'),
  ('services', 'item5_desc', 'Strategic commercial leasing solutions connecting businesses with premium spaces.', 'TEXT', 'Service 5 Description'),
  ('services', 'item5_icon', 'briefcase', 'TEXT', 'Service 5 Icon'),
  ('services', 'item6_title', 'Land Acquisition', 'TEXT', 'Service 6 Title'),
  ('services', 'item6_desc', 'Identifying and securing prime land opportunities for development.', 'TEXT', 'Service 6 Description'),
  ('services', 'item6_icon', 'map-pin', 'TEXT', 'Service 6 Icon'),

  ('testimonials', 'title', 'What Our Clients Say', 'TEXT', 'Testimonials Title'),
  ('testimonials', 'item1_name', 'James Okafor', 'TEXT', 'Testimonial 1 Name'),
  ('testimonials', 'item1_role', 'Property Owner', 'TEXT', 'Testimonial 1 Role'),
  ('testimonials', 'item1_text', 'Empire Investments transformed my portfolio. Their team''s expertise and dedication delivered returns beyond my expectations.', 'TEXT', 'Testimonial 1 Text'),
  ('testimonials', 'item2_name', 'Sarah Mitchell', 'TEXT', 'Testimonial 2 Name'),
  ('testimonials', 'item2_role', 'Business Owner', 'TEXT', 'Testimonial 2 Role'),
  ('testimonials', 'item2_text', 'The renovation of our commercial property was handled professionally from start to finish. Absolutely outstanding results.', 'TEXT', 'Testimonial 2 Text'),
  ('testimonials', 'item3_name', 'David Adeleke', 'TEXT', 'Testimonial 3 Name'),
  ('testimonials', 'item3_role', 'Real Estate Developer', 'TEXT', 'Testimonial 3 Role'),
  ('testimonials', 'item3_text', 'Partnering with Empire Investments has been one of the best business decisions I''ve made. Highly professional and results-driven.', 'TEXT', 'Testimonial 3 Text'),

  ('contact', 'title', 'Get In Touch', 'TEXT', 'Contact Title'),
  ('contact', 'subtitle', 'Ready to start your next property project? Contact us today.', 'TEXT', 'Contact Subtitle'),
  ('contact', 'address', 'Lagos, Nigeria', 'TEXT', 'Address'),
  ('contact', 'phone', '+234 800 EMPIRE', 'TEXT', 'Phone Number'),
  ('contact', 'email', 'info@empireinvestments.com', 'TEXT', 'Email Address'),
  ('contact', 'hours', 'Mon - Fri: 8:00 AM - 6:00 PM', 'TEXT', 'Business Hours'),
  ('contact', 'map_url', 'https://www.google.com/maps/embed?pb=...', 'URL', 'Google Maps Embed URL'),

  ('footer', 'tagline', 'Building Wealth. Creating Legacies.', 'TEXT', 'Footer Tagline'),
  ('footer', 'copyright', '© 2024 Empire Investments Int''l. All rights reserved.', 'TEXT', 'Copyright Text'),
  ('footer', 'site_title', 'Empire Investments Int''l', 'TEXT', 'Site Title'),
  ('footer', 'whatsapp_url',  '', 'URL', 'WhatsApp URL'),
  ('footer', 'instagram_url', '', 'URL', 'Instagram URL'),
  ('footer', 'facebook_url',  '', 'URL', 'Facebook URL'),
  ('footer', 'twitter_url',   '', 'URL', 'Twitter/X URL'),
  ('footer', 'linkedin_url',  '', 'URL', 'LinkedIn URL'),
  ('footer', 'youtube_url',   '', 'URL', 'YouTube URL'),
  ('footer', 'tiktok_url',    '', 'URL', 'TikTok URL'),
  ('footer', 'telegram_url',  '', 'URL', 'Telegram URL'),

  ('seo', 'site_title', 'Empire Investments Int''l | Real Estate', 'TEXT', 'SEO Site Title'),
  ('seo', 'description', 'Premier real estate firm delivering exceptional results and transforming communities.', 'TEXT', 'SEO Meta Description'),
  ('seo', 'keywords', 'real estate, property development, renovation, Nigeria', 'TEXT', 'SEO Keywords'),
  ('seo', 'og_image', '/images/og-image.jpg', 'IMAGE_URL', 'OG Share Image');
