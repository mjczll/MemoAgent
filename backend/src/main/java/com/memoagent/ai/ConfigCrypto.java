package com.memoagent.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 配置敏感字段（模型 API Key）的加密器：AES-256-GCM。
 * <p>
 * 主密钥来自环境变量 MEMOAGENT_CONFIG_SECRET（对应配置项 memoagent.config-secret）：
 * 本地开发不设置时使用内置默认值（只防「直接看库」，防不了拿到代码的人）；
 * 部署到服务器时务必设置独立主密钥——更换主密钥后，已加密的密钥无法解密，
 * 需要到设置页重新填写各通道的 API Key。
 * <p>
 * 密文格式：enc:v1:&lt;base64(iv + ciphertext)&gt;；不带前缀的值视为明文（兼容迁移）原样返回。
 */
@Slf4j
@Component
public class ConfigCrypto {

    private static final String PREFIX = "enc:v1:";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final SecretKey key;

    public ConfigCrypto(@Value("${memoagent.config-secret:}") String secret) {
        String effective = StringUtils.hasText(secret) ? secret.trim() : "memoagent-local-default";
        if (!StringUtils.hasText(secret)) {
            log.warn("未配置主密钥 memoagent.config-secret（环境变量 MEMOAGENT_CONFIG_SECRET），"
                    + "模型 API Key 使用内置默认密钥加密——部署到服务器前请务必设置独立主密钥");
        }
        try {
            byte[] raw = MessageDigest.getInstance("SHA-256").digest(effective.getBytes(StandardCharsets.UTF_8));
            this.key = new SecretKeySpec(raw, "AES");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("初始化配置加密器失败", exception);
        }
    }

    /** 明文 → 密文；空值或已是密文（带前缀）时原样返回。 */
    public String encrypt(String plain) {
        if (!StringUtils.hasText(plain) || plain.startsWith(PREFIX)) {
            return plain;
        }
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            new SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(GCM_IV_BYTES + ciphertext.length)
                    .put(iv).put(ciphertext).array();
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (Exception exception) {
            throw new IllegalStateException("配置密钥加密失败", exception);
        }
    }

    /** 密文 → 明文；空值或明文（无前缀）原样返回；解密失败（如主密钥被更换）返回空串并告警。 */
    public String decrypt(String stored) {
        if (!StringUtils.hasText(stored) || !stored.startsWith(PREFIX)) {
            return stored;
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, all, 0, GCM_IV_BYTES));
            return new String(cipher.doFinal(all, GCM_IV_BYTES, all.length - GCM_IV_BYTES), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            log.warn("配置密钥解密失败（主密钥可能已被更换），该通道的 API Key 需要到设置页重新填写");
            return "";
        }
    }
}
