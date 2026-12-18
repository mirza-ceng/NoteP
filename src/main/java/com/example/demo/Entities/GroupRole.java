package com.example.demo.Entities;

/**
 * Grup içi üyelik rollerini tanımlar.
 * OWNER: Grup kurucusu (tam yetki)
 * ADMIN: Yönetici (moderasyon, üye atma, davet yönetimi)
 * MEMBER: Standart üye (not paylaşma, kendi notunu düzenleme, QR davet üretme)
 * VIEWER: Salt-okunur üye (notları okuma, AI sohbet, kendi notlarına kopyalama)
 */
public enum GroupRole {
    OWNER,
    ADMIN,
    MEMBER,
    VIEWER
}
