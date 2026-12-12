# Проверка Skin Wardrobe 1.2.0

Minecraft 26.3, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3, Java 25. В тесте участвовали два процесса Minecraft с модом. Второй клиент подключался по TCP к встроенному серверу через 127.0.0.1 с отключённой проверкой учётных записей в тестовом мире.

Проверены фактические текстуры модели и списка игроков при подключении, смене скина и сбросе. В отдельном сценарии на клиенте-наблюдателе созданы тестовые игроки с подписанной исходной текстурой и без текстуры. Для них также проверены вторая смена, сброс и содержимое пакета для вновь подключающихся игроков.

Подлинный вход через Microsoft на сервер с online-mode=true, сторонние лаунчеры и взаимодействие с другими модами скинов не проверялись. В тесте применялись уже подписанные текстуры. Новые изображения в MineSkin не отправлялись.

## Результаты Fabric Client GameTest

- K opens wardrobe
- cancel keeps PNG
- confirm archives PNG
- OfflineTest tab and model
- OfflineTest late join
- OfflineTest second change
- OfflineTest reset
- SignedTest tab and model
- SignedTest late join
- SignedTest second change
- SignedTest reset
- Escape keeps server copy
- confirmed server removal
- TCP host sees guest change
- TCP host sees guest reset
- all tests
- TCP guest sees host skin on join
- TCP guest sees host reset
