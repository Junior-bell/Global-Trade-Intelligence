-- HS versions and the 20 curated HS-2 chapters for GTIE v0.1.
INSERT INTO core.hs_version(code, name, effective_from, effective_to, description) VALUES
 ('HS2017', 'Harmonized System 2017', 2017, 2021, 'HS nomenclature used for 2017-2021 trade years'),
 ('HS2022', 'Harmonized System 2022', 2022, 2027, 'HS nomenclature used for 2022-2027 trade years');

INSERT INTO core.commodity(code, name, description) VALUES
 ('85', 'Electrical machinery and equipment', 'Electrical machinery, sound recorders, television equipment and parts'),
 ('84', 'Machinery and mechanical appliances', 'Nuclear reactors, boilers, machinery and mechanical appliances'),
 ('87', 'Vehicles and transport equipment', 'Vehicles, parts and accessories, railway and other transport equipment'),
 ('30', 'Pharmaceutical products', 'Pharmaceutical products and medicaments'),
 ('29', 'Organic chemicals', 'Organic chemical products'),
 ('39', 'Plastics and plastic articles', 'Plastics and articles thereof'),
 ('73', 'Articles of iron or steel', 'Articles of iron or steel'),
 ('72', 'Iron and steel', 'Iron and steel base metals'),
 ('90', 'Optical, medical and precision instruments', 'Optical, photographic, measuring, medical and precision instruments'),
 ('61', 'Apparel and clothing (knitted)', 'Articles of apparel and clothing accessories, knitted or crocheted'),
 ('62', 'Apparel and clothing (woven)', 'Articles of apparel and clothing accessories, not knitted or crocheted'),
 ('63', 'Other made-up textiles', 'Other made-up textile articles, sets, worn clothing and rags'),
 ('52', 'Cotton', 'Cotton and cotton products'),
 ('64', 'Footwear', 'Footwear, gaiters and the like and parts'),
 ('42', 'Leather goods and travel goods', 'Articles of leather, saddlery, travel goods and handbags'),
 ('71', 'Precious metals, stones and jewellery', 'Natural or cultured pearls, precious stones and metals, imitation jewellery'),
 ('28', 'Inorganic chemicals', 'Inorganic chemicals, organic or inorganic compounds of precious metals, isotopes'),
 ('40', 'Rubber and rubber articles', 'Rubber and articles thereof'),
 ('32', 'Dyes, pigments and paints', 'Tanning or dyeing extracts, dyes, pigments, paints, varnishes and putties'),
 ('94', 'Furniture and lighting', 'Furniture, bedding, mattresses, lamps and lighting fittings');

INSERT INTO core.hs_code(version_code, code, level, description)
SELECT v.code, c.code, 2, c.description
FROM core.hs_version v CROSS JOIN core.commodity c
WHERE v.code IN ('HS2017', 'HS2022');
