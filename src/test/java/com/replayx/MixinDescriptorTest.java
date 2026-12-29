package com.replayx;

import org.junit.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Offline guard against runtime MixinApplyErrors: parses the real compiled ReplayX mixin
 * classes and the real Minecraft 26.2 target classes with ASM and verifies that every
 * {@code @Inject} handler has the exact descriptor Mixin requires (CallbackInfo for void
 * targets, CallbackInfoReturnable for value-returning targets, plus matching parameter types).
 */
public class MixinDescriptorTest {
	private static final String[] MIXIN_CLASSES = {
			"CameraMixin", "ClientPacketListenerAccessor", "ClientPacketListenerMixin",
			"GameRendererMixin", "IntegratedServerMixin", "LocalPlayerMixin", "TitleScreenMixin"
	};

	private record InjectSpec(String targetMethod, Type[] handlerParams, Type handlerReturn) {
	}

	private record TargetMethod(String name, Type[] params, Type returnType) {
	}

	@Test
	public void everyInjectHandlerMatchesRealMinecraftMethod() throws IOException {
		int checked = 0;
		for (String simpleName : MIXIN_CLASSES) {
			String internal = "com/replayx/mixin/" + simpleName;
			String targetClass = readTargetClass(internal);
			List<InjectSpec> injects = readInjects(internal);
			List<TargetMethod> targetMethods = readTargetMethods(targetClass);
			assertFalse("No @Mixin target found in " + simpleName, targetClass.isEmpty());

			for (InjectSpec inject : injects) {
				checked++;
				assertTrue("Handler is missing callback parameter in " + simpleName,
						inject.handlerParams.length >= 1);
				Type callback = inject.handlerParams[inject.handlerParams.length - 1];
				boolean isCi = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;".equals(callback.getDescriptor());
				boolean isCir = callback.getDescriptor().startsWith("Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;");
				assertTrue("Invalid Mixin callback in " + simpleName + ": " + callback, isCi || isCir);

				Type[] expectedParams = new Type[inject.handlerParams.length - 1];
				System.arraycopy(inject.handlerParams, 0, expectedParams, 0, expectedParams.length);

				TargetMethod matched = null;
				for (TargetMethod m : targetMethods) {
					if (!m.name.equals(inject.targetMethod)) continue;
					if (m.params.length != expectedParams.length) continue;
					boolean same = true;
					for (int i = 0; i < expectedParams.length; i++) {
						if (!m.params[i].equals(expectedParams[i])) { same = false; break; }
					}
					if (same) { matched = m; break; }
				}
				assertNotNull("No target method " + inject.targetMethod + " with matching params for "
						+ simpleName + " in " + targetClass, matched);
				boolean voidTarget = matched.returnType.getSort() == Type.VOID;
				assertEquals("Wrong callback type for " + targetClass + "." + inject.targetMethod
								+ " (returns " + matched.returnType + ") in " + simpleName,
						voidTarget, isCi);
				assertTrue("Unused return value handler must be void in " + simpleName,
						inject.handlerReturn.getSort() == Type.VOID);
			}
		}
		assertTrue("Expected to verify at least 6 @Inject handlers, found " + checked, checked >= 6);
	}

	private static String readTargetClass(String mixinInternal) throws IOException {
		String[] out = {""};
		new ClassReader(bytes(mixinInternal)).accept(new ClassVisitor(Opcodes.ASM9) {
			@Override
			public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
				if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(descriptor)) return null;
				return new AnnotationVisitor(Opcodes.ASM9) {
					@Override
					public AnnotationVisitor visitArray(String name) {
						if (!"value".equals(name)) return null;
						return new AnnotationVisitor(Opcodes.ASM9) {
							@Override
							public void visit(String ignored, Object value) {
								if (value instanceof Type t && out[0].isEmpty()) out[0] = t.getInternalName();
							}
						};
					}

					@Override
					public void visit(String name, Object value) {
						if ("value".equals(name) && value instanceof Type t && out[0].isEmpty()) {
							out[0] = t.getInternalName();
						}
					}
				};
			}
		}, 0);
		return out[0];
	}

	private static List<InjectSpec> readInjects(String mixinInternal) throws IOException {
		List<InjectSpec> out = new ArrayList<>();
		new ClassReader(bytes(mixinInternal)).accept(new ClassVisitor(Opcodes.ASM9) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor,
											 String signature, String[] exceptions) {
				MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
				return new MethodVisitor(Opcodes.ASM9, mv) {
					@Override
					public AnnotationVisitor visitAnnotation(String annDesc, boolean visible) {
						if (!"Lorg/spongepowered/asm/mixin/injection/Inject;".equals(annDesc)) return null;
						String[] method = {""};
						return new AnnotationVisitor(Opcodes.ASM9) {
							@Override
							public AnnotationVisitor visitArray(String key) {
								if (!"method".equals(key)) return null;
								return new AnnotationVisitor(Opcodes.ASM9) {
									@Override
									public void visit(String ignored, Object value) {
										if (value instanceof String s && method[0].isEmpty()) method[0] = s;
									}
								};
							}

							@Override
							public void visit(String key, Object value) {
								if ("method".equals(key) && value instanceof String s) method[0] = s;
							}

							@Override
							public void visitEnd() {
								String raw = method[0];
								int paren = raw.indexOf('(');
								String targetName = paren >= 0 ? raw.substring(0, paren) : raw;
								out.add(new InjectSpec(targetName, Type.getArgumentTypes(descriptor),
										Type.getReturnType(descriptor)));
							}
						};
					}
				};
			}
		}, 0);
		return out;
	}

	private static List<TargetMethod> readTargetMethods(String targetInternal) throws IOException {
		List<TargetMethod> out = new ArrayList<>();
		new ClassReader(bytes(targetInternal)).accept(new ClassVisitor(Opcodes.ASM9) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor,
											 String signature, String[] exceptions) {
				out.add(new TargetMethod(name, Type.getArgumentTypes(descriptor), Type.getReturnType(descriptor)));
				return null;
			}
		}, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		return out;
	}

	private static byte[] bytes(String internalName) throws IOException {
		try (InputStream in = MixinDescriptorTest.class.getClassLoader()
				.getResourceAsStream(internalName + ".class")) {
			assertNotNull("Class not found on test classpath: " + internalName, in);
			return in.readAllBytes();
		}
	}
}
