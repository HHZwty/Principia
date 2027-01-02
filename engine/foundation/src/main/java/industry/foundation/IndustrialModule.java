package industry.foundation;

/**
 * 本地坐标系中的端口声明。每个面每个域最多一个端口，空面返回 null。
 * 仅在编译连接时调用，声明必须稳定，不读取瞬时转速或工件状态。
 */
@FunctionalInterface
public interface IndustrialModule {
    Port port(Axis normal, int side, Port.Domain domain);
}
