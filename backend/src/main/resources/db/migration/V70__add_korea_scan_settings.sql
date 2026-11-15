-- CR-205 한국 수행 공고 수집 (POL-045, BIZ-149~151). 표와 칸은 바꾸지 않는다.
-- 미국에도 흔한 이름(Walker, Henry, Carroll, Casey)은 주소만 적은 미국 공고에 걸리지 않게 Camp 를 붙여 둔다
INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('KOREA_SCAN_MAX_DAYS', '30', '한국 수행 찾기 창의 최대 일수'),
('KOREA_PLACE_TERMS',
 'Korea,Seoul,Yongsan,Pyeongtaek,Camp Humphreys,USAG Humphreys,Osan,Kunsan,Gunsan,Daegu,Taegu,Camp Walker,Camp Henry,Camp Carroll,Waegwan,Camp Casey,Camp Hovey,Dongducheon,Uijeongbu,Camp Mujuk,Pohang,Chinhae,Jinhae,Busan,Pusan,Gimhae,Sacheon,Gwangju,Suwon,Cheongju,Panmunjom,Camp Bonifas,Yongin,K-16 Air Base',
 '한국 수행으로 보는 수행 장소 주소의 한국 지명(쉼표로 나눔)'),
('AWARDEE_PLACEHOLDER_NAMES', 'See Description', '업체 이름이 아닌 SAM 낙찰 업체 자리표시 값(쉼표로 나눔)');
