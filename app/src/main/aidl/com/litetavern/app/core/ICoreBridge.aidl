// 主进程与 :core 服务进程的唯一桥。
// M0 只做版本往返；M2 起承载大卡导入，M3 起承载向量批处理。
package com.litetavern.app.core;

interface ICoreBridge {
    /** 返回 core 进程版本串，用于双进程连通性自证 */
    String version();

    /** 导入指定路径的角色卡 PNG，返回人类可读的结果描述（M2 实现） */
    String importCard(String path);
}
