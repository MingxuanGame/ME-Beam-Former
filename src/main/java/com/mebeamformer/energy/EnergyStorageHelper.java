package com.mebeamformer.energy;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

public class EnergyStorageHelper {
    // 只缓存可选模组的接口信息。方块、朝向和可用的能量接口在运行时都可能变化。
    @Nullable
    private static final FluxApi FLUX = FluxApi.load();

    private record FluxApi(BlockCapability<?, ?> capability, Method canExtract, Method canReceive,
                           Method extract, Method receive, Method stored) {
        @Nullable
        static FluxApi load() {
            try {
                Class<?> caps = Class.forName("sonar.fluxnetworks.api.FluxCapabilities");
                if (!(caps.getField("BLOCK").get(null) instanceof BlockCapability<?, ?> cap)) return null;

                // 从公共接口解析方法，兼容非公开的实现类和动态代理。
                Class<?> type = cap.typeClass();
                return new FluxApi(cap,
                    type.getMethod("canExtract"),
                    type.getMethod("canReceive"),
                    type.getMethod("extractEnergyL", long.class, boolean.class),
                    type.getMethod("receiveEnergyL", long.class, boolean.class),
                    type.getMethod("getEnergyStoredL"));
            } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                return null; // 未安装或 API 不兼容，沿用其他能量接口。
            }
        }
    }

    @Nullable
    private static <C> Object getStorage(BlockCapability<?, C> capability, Level level, BlockEntity be, @Nullable Direction side) {
        return level.getCapability(capability, be.getBlockPos(), be.getBlockState(), be, capability.contextClass().cast(side));
    }

    public static long extractEnergy(BlockEntity be, @Nullable Direction side, long maxExtract, boolean simulate) {
        if (be == null || be.isRemoved()) return -1;
        Level level = be.getLevel();
        if (level == null) return -1;

        long fluxExtracted = tryExtractFluxEnergy(be, level, side, maxExtract, simulate);
        if (fluxExtracted >= 0) {
            return fluxExtracted;
        }

        long gtExtracted = tryExtractGTEnergy(be, level, side, maxExtract, simulate);
        if (gtExtracted >= 0) {
            return gtExtracted;
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        if (normalCap != null && normalCap.canExtract()) {
            int maxInt = (int) Math.min(maxExtract, Integer.MAX_VALUE);
            return normalCap.extractEnergy(maxInt, simulate);
        }
        
        return -1;
    }
    
    public static long insertEnergy(BlockEntity be, @Nullable Direction side, long maxInsert, boolean simulate) {
        if (be == null || be.isRemoved()) return -1;
        Level level = be.getLevel();
        if (level == null) return -1;

        long fluxInserted = tryInsertFluxEnergy(be, level, side, maxInsert, simulate);
        if (fluxInserted >= 0) {
            return fluxInserted;
        }

        long gtInserted = tryInsertGTEnergy(be, level, side, maxInsert, simulate);
        if (gtInserted >= 0) {
            return gtInserted;
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        if (normalCap != null && normalCap.canReceive()) {
            int maxInt = (int) Math.min(maxInsert, Integer.MAX_VALUE);
            return normalCap.receiveEnergy(maxInt, simulate);
        }
        
        return -1;
    }
    
    public static boolean canExtract(BlockEntity be, @Nullable Direction side) {
        if (be == null || be.isRemoved()) return false;
        Level level = be.getLevel();
        if (level == null) return false;

        if (FLUX != null) {
            try {
                Object storage = getStorage(FLUX.capability, level, be, side);
                if (storage != null && (boolean) FLUX.canExtract.invoke(storage)) return true;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 回退到标准 FE。
            }
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        return normalCap != null && normalCap.canExtract();
    }
    
    public static boolean canReceive(BlockEntity be, @Nullable Direction side) {
        if (be == null || be.isRemoved()) return false;
        Level level = be.getLevel();
        if (level == null) return false;

        if (FLUX != null) {
            try {
                Object storage = getStorage(FLUX.capability, level, be, side);
                if (storage != null && (boolean) FLUX.canReceive.invoke(storage)) return true;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 回退到标准 FE。
            }
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        return normalCap != null && normalCap.canReceive();
    }
    
    public static long getEnergyStored(BlockEntity be, @Nullable Direction side) {
        if (be == null || be.isRemoved()) return 0;
        Level level = be.getLevel();
        if (level == null) return 0;

        if (FLUX != null) {
            try {
                Object storage = getStorage(FLUX.capability, level, be, side);
                if (storage != null) return (long) FLUX.stored.invoke(storage);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 回退到标准 FE。
            }
        }

        IEnergyStorage normalCap = level.getCapability(
            Capabilities.EnergyStorage.BLOCK,
            be.getBlockPos(),
            be.getBlockState(),
            be,
            side
        );
        return normalCap != null ? normalCap.getEnergyStored() : 0;
    }

    private static long tryExtractFluxEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxExtract, boolean simulate) {
        if (FLUX == null) return -1;
        try {
            Object storage = getStorage(FLUX.capability, level, be, side);
            if (storage != null && (boolean) FLUX.canExtract.invoke(storage)) {
                return (long) FLUX.extract.invoke(storage, maxExtract, simulate);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 回退到 GT 或标准 FE。
        }
        return -1;
    }

    private static long tryInsertFluxEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxInsert, boolean simulate) {
        if (FLUX == null) return -1;
        try {
            Object storage = getStorage(FLUX.capability, level, be, side);
            if (storage != null && (boolean) FLUX.canReceive.invoke(storage)) {
                return (long) FLUX.receive.invoke(storage, maxInsert, simulate);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 回退到 GT 或标准 FE。
        }
        return -1;
    }

    private static long tryExtractGTEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxExtractFE, boolean simulate) {
        if (!GTEnergyAdapter.isGTAvailable()) return -1;
        
        try {
            if (!(GTEnergyAdapter.getGTCapability() instanceof BlockCapability<?, ?> gtCap)) return -1;
            Object gtContainer = getStorage(gtCap, level, be, side);

            if (gtContainer != null) {
                java.lang.reflect.Method outputsEnergyMethod = gtContainer.getClass().getMethod("outputsEnergy", Direction.class);
                boolean canOutput = (Boolean) outputsEnergyMethod.invoke(gtContainer, side);
                
                if (canOutput) {
                    java.lang.reflect.Method getEnergyStoredMethod = gtContainer.getClass().getMethod("getEnergyStored");
                    long storedEU = (Long) getEnergyStoredMethod.invoke(gtContainer);
                    
                    if (storedEU > 0) {
                        long maxExtractEU = GTEnergyAdapter.feToEU(maxExtractFE);
                        long toExtractEU = Math.min(storedEU, maxExtractEU);
                        
                        if (!simulate) {
                            java.lang.reflect.Method changeEnergyMethod = gtContainer.getClass().getMethod("changeEnergy", long.class);
                            long extractedEU = -(Long) changeEnergyMethod.invoke(gtContainer, -toExtractEU);
                            return GTEnergyAdapter.euToFE(extractedEU);
                        } else {
                            return GTEnergyAdapter.euToFE(toExtractEU);
                        }
                    }
                }
            }
        } catch (Exception e) {
        }
        
        return -1;
    }
    
    private static long tryInsertGTEnergy(BlockEntity be, Level level, @Nullable Direction side, long maxInsertFE, boolean simulate) {
        if (!GTEnergyAdapter.isGTAvailable()) return -1;
        
        try {
            if (!(GTEnergyAdapter.getGTCapability() instanceof BlockCapability<?, ?> gtCap)) return -1;
            Object gtContainer = getStorage(gtCap, level, be, side);

            if (gtContainer != null) {
                java.lang.reflect.Method inputsEnergyMethod = gtContainer.getClass().getMethod("inputsEnergy", Direction.class);
                boolean canInput = (Boolean) inputsEnergyMethod.invoke(gtContainer, side);
                
                if (canInput) {
                    java.lang.reflect.Method getInputVoltageMethod = gtContainer.getClass().getMethod("getInputVoltage");
                    java.lang.reflect.Method getInputAmperageMethod = gtContainer.getClass().getMethod("getInputAmperage");
                    java.lang.reflect.Method getEnergyCanBeInsertedMethod = gtContainer.getClass().getMethod("getEnergyCanBeInserted");
                    
                    long voltage = (Long) getInputVoltageMethod.invoke(gtContainer);
                    long amperage = (Long) getInputAmperageMethod.invoke(gtContainer);
                    long canInsertEU = (Long) getEnergyCanBeInsertedMethod.invoke(gtContainer);
                    
                    if (canInsertEU > 0) {
                        long maxInsertEU = GTEnergyAdapter.feToEU(maxInsertFE);
                        long toInsertEU = Math.min(canInsertEU, maxInsertEU);
                        
                        long maxByVoltageAmperage = voltage * amperage;
                        toInsertEU = Math.min(toInsertEU, maxByVoltageAmperage);
                        
                        if (toInsertEU > 0) {
                            if (!simulate) {
                                long actualVoltage = Math.min(voltage, toInsertEU);
                                long actualAmperage = Math.min(amperage, toInsertEU / Math.max(actualVoltage, 1));
                                
                                java.lang.reflect.Method acceptEnergyMethod = gtContainer.getClass().getMethod(
                                    "acceptEnergyFromNetwork", Direction.class, long.class, long.class
                                );
                                long acceptedAmperage = (Long) acceptEnergyMethod.invoke(gtContainer, side, actualVoltage, actualAmperage);
                                long insertedEU = actualVoltage * acceptedAmperage;
                                return GTEnergyAdapter.euToFE(insertedEU);
                            } else {
                                return GTEnergyAdapter.euToFE(toInsertEU);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
        }
        
        return -1;
    }
}

