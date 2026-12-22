; ModuleID = 'fixtures.m'
source_filename = "fixtures.m"
target datalayout = "e-m:o-p270:32:32-p271:32:32-p272:64:64-i64:64-i128:128-n32:64-S128-Fn32"
target triple = "arm64-apple-ios15.0.0"

%struct._objc_cache = type opaque
%struct._class_t = type { ptr, ptr, ptr, ptr, ptr }
%struct._class_ro_t = type { i32, i32, i32, ptr, ptr, ptr, ptr, ptr, ptr, ptr }
%struct._objc_method = type { ptr, ptr, ptr }
%struct._opaque_pthread_mutex_t = type { i64, [56 x i8] }
%struct.__NSConstantString_tag = type { ptr, i32, ptr, i64 }
%struct.dispatch_queue_s = type opaque
%struct.ThreadLocalData = type { i32 }

@_objc_empty_cache = external global %struct._objc_cache
@"OBJC_METACLASS_$_NSObject" = external global %struct._class_t
@"OBJC_METACLASS_$_UIView" = external global %struct._class_t
@OBJC_CLASS_NAME_ = private unnamed_addr constant [8 x i8] c"FixView\00", section "__TEXT,__objc_classname,cstring_literals", align 1
@"_OBJC_METACLASS_RO_$_FixView" = internal global %struct._class_ro_t { i32 1, i32 40, i32 40, ptr null, ptr @OBJC_CLASS_NAME_, ptr null, ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@"OBJC_METACLASS_$_FixView" = global %struct._class_t { ptr @"OBJC_METACLASS_$_NSObject", ptr @"OBJC_METACLASS_$_UIView", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_METACLASS_RO_$_FixView" }, section "__DATA, __objc_data", align 8
@"OBJC_CLASS_$_UIView" = external global %struct._class_t
@OBJC_METH_VAR_NAME_ = private unnamed_addr constant [6 x i8] c"paint\00", section "__TEXT,__objc_methname,cstring_literals", align 1
@OBJC_METH_VAR_TYPE_ = private unnamed_addr constant [8 x i8] c"v16@0:8\00", section "__TEXT,__objc_methtype,cstring_literals", align 1
@"_OBJC_$_INSTANCE_METHODS_FixView" = internal global { i32, i32, [1 x %struct._objc_method] } { i32 24, i32 1, [1 x %struct._objc_method] [%struct._objc_method { ptr @OBJC_METH_VAR_NAME_, ptr @OBJC_METH_VAR_TYPE_, ptr @"\01-[FixView paint]" }] }, section "__DATA, __objc_const", align 8
@"_OBJC_CLASS_RO_$_FixView" = internal global %struct._class_ro_t { i32 0, i32 8, i32 8, ptr null, ptr @OBJC_CLASS_NAME_, ptr @"_OBJC_$_INSTANCE_METHODS_FixView", ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@"OBJC_CLASS_$_FixView" = global %struct._class_t { ptr @"OBJC_METACLASS_$_FixView", ptr @"OBJC_CLASS_$_UIView", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_CLASS_RO_$_FixView" }, section "__DATA, __objc_data", align 8
@sem = internal global ptr null, align 8
@heldMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@javaMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@"OBJC_CLASS_$_UIApplication" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_" = internal global ptr @"OBJC_CLASS_$_UIApplication", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@"OBJC_CLASS_$_NSThread" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_.1" = internal global ptr @"OBJC_CLASS_$_NSThread", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@cn1MainQueueSpecificKey = internal global i8 0, align 1
@_NSConcreteStackBlock = external global ptr
@.str = private unnamed_addr constant [6 x i8] c"v8@?0\00", align 1
@"__block_descriptor_40_e8_32o_e5_v8\01?0l" = linkonce_odr hidden unnamed_addr constant { i64, i64, ptr, ptr, ptr, i64 } { i64 0, i64 40, ptr @__copy_helper_block_e8_32o, ptr @__destroy_helper_block_e8_32o, ptr @.str, i64 256 }, align 8
@"OBJC_CLASS_$_UIColor" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_.2" = internal global ptr @"OBJC_CLASS_$_UIColor", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@"OBJC_CLASS_$_UIImage" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_.3" = internal global ptr @"OBJC_CLASS_$_UIImage", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@__CFConstantStringClassReference = external global [0 x i32]
@.str.4 = private unnamed_addr constant [2 x i8] c"x\00", section "__TEXT,__cstring,cstring_literals", align 1
@_unnamed_cfstring_ = private global %struct.__NSConstantString_tag { ptr @__CFConstantStringClassReference, i32 1992, ptr @.str.4, i64 1 }, section "__DATA,__cfstring", align 8 #0
@_dispatch_main_q = external global %struct.dispatch_queue_s, align 1
@"OBJC_LABEL_CLASS_$" = private global [1 x ptr] [ptr @"OBJC_CLASS_$_FixView"], section "__DATA,__objc_classlist,regular,no_dead_strip", align 8
@llvm.compiler.used = appending global [9 x ptr] [ptr @OBJC_CLASS_NAME_, ptr @OBJC_METH_VAR_NAME_, ptr @OBJC_METH_VAR_TYPE_, ptr @"_OBJC_$_INSTANCE_METHODS_FixView", ptr @"OBJC_CLASSLIST_REFERENCES_$_", ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", ptr @"OBJC_CLASSLIST_REFERENCES_$_.2", ptr @"OBJC_CLASSLIST_REFERENCES_$_.3", ptr @"OBJC_LABEL_CLASS_$"], section "llvm.metadata"

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @"\01-[FixView paint]"(ptr noundef %0, ptr noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %5 = load ptr, ptr %3, align 8
  call void @"objc_msgSend$setNeedsDisplay"(ptr noundef %5, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$setNeedsDisplay"(ptr, ptr, ...)

; Function Attrs: noinline nounwind optnone ssp uwtable(sync)
define void @com_codename1_Fix_waitActive__() #2 {
  %1 = load ptr, ptr @sem, align 8
  %2 = call i64 @dispatch_semaphore_wait(ptr noundef %1, i64 noundef -1) #9
  ret void
}

; Function Attrs: nounwind
declare i64 @dispatch_semaphore_wait(ptr noundef, i64 noundef) #3

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_waitParked__() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = call ptr @getThreadLocalData()
  store ptr %3, ptr %1, align 8
  %4 = load ptr, ptr %1, align 8
  %5 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %4, i32 0, i32 0
  store i32 0, ptr %2, align 4
  %6 = load i32, ptr %2, align 4
  store atomic i32 %6, ptr %5 release, align 4
  %7 = load ptr, ptr @sem, align 8
  %8 = call i64 @dispatch_semaphore_wait(ptr noundef %7, i64 noundef -1) #9
  br label %9

9:                                                ; preds = %14, %0
  %10 = load ptr, ptr %1, align 8
  %11 = call i32 @cn1GcTryResumeActive(ptr noundef %10)
  %12 = icmp ne i32 %11, 0
  %13 = xor i1 %12, true
  br i1 %13, label %14, label %15

14:                                               ; preds = %9
  br label %9, !llvm.loop !12

15:                                               ; preds = %9
  ret void
}

declare ptr @getThreadLocalData() #4

declare i32 @cn1GcTryResumeActive(ptr noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_holder__() #1 {
  call void @holderWaits()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @holderWaits() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = call i32 @pthread_mutex_lock(ptr noundef @heldMutex)
  %4 = call ptr @getThreadLocalData()
  store ptr %4, ptr %1, align 8
  %5 = load ptr, ptr %1, align 8
  %6 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %5, i32 0, i32 0
  store i32 0, ptr %2, align 4
  %7 = load i32, ptr %2, align 4
  store atomic i32 %7, ptr %6 release, align 4
  %8 = load ptr, ptr @sem, align 8
  %9 = call i64 @dispatch_semaphore_wait(ptr noundef %8, i64 noundef -1) #9
  br label %10

10:                                               ; preds = %15, %0
  %11 = load ptr, ptr %1, align 8
  %12 = call i32 @cn1GcTryResumeActive(ptr noundef %11)
  %13 = icmp ne i32 %12, 0
  %14 = xor i1 %13, true
  br i1 %14, label %15, label %16

15:                                               ; preds = %10
  br label %10, !llvm.loop !14

16:                                               ; preds = %10
  %17 = call i32 @pthread_mutex_unlock(ptr noundef @heldMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_contender__() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @heldMutex)
  %2 = call i32 @pthread_mutex_unlock(ptr noundef @heldMutex)
  ret void
}

declare i32 @pthread_mutex_lock(ptr noundef) #4

declare i32 @pthread_mutex_unlock(ptr noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_javaUnderLock__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = call i32 @pthread_mutex_lock(ptr noundef @javaMutex)
  %4 = load ptr, ptr %2, align 8
  call void @com_codename1_Java_callback__(ptr noundef %4)
  %5 = call i32 @pthread_mutex_unlock(ptr noundef @javaMutex)
  ret void
}

declare void @com_codename1_Java_callback__(ptr noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
; An entry calling a helper with no body in the module: walked as returning at once,
; so it must be counted as an unknown external (SELF_TEST_UNKNOWN).
define void @com_codename1_Fix_missingHelper__(ptr noundef %0) #1 {
  call void @cn1FixMissingHelper(ptr noundef %0)
  ret void
}

declare void @cn1FixMissingHelper(ptr noundef) #4

define void @com_codename1_Fix_uikitDirect__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void @"objc_msgSend$paint"(ptr noundef %3, ptr noundef undef)
  %4 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_", align 8
  %5 = call ptr @"objc_msgSend$sharedApplication"(ptr noundef %4, ptr noundef undef)
  %6 = call ptr @"objc_msgSend$keyWindow"(ptr noundef %5, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$paint"(ptr, ptr, ...)

declare ptr @"objc_msgSend$sharedApplication"(ptr, ptr, ...)

declare ptr @"objc_msgSend$keyWindow"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_uikitGuarded__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  %3 = alloca <{ ptr, i32, i32, ptr, ptr, ptr }>, align 8
  store ptr %0, ptr %2, align 8
  %4 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", align 8
  %5 = call zeroext i1 @"objc_msgSend$isMainThread"(ptr noundef %4, ptr noundef undef)
  br i1 %5, label %9, label %6

6:                                                ; preds = %1
  %7 = call ptr @dispatch_get_specific(ptr noundef @cn1MainQueueSpecificKey) #10
  %8 = icmp ne ptr %7, null
  br i1 %8, label %9, label %13

9:                                                ; preds = %6, %1
  %10 = load ptr, ptr %2, align 8
  call void @"objc_msgSend$paint"(ptr noundef %10, ptr noundef undef)
  %11 = load ptr, ptr @sem, align 8
  %12 = call i64 @dispatch_semaphore_wait(ptr noundef %11, i64 noundef -1) #9
  br label %13

13:                                               ; preds = %9, %6
  %14 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", align 8
  %15 = call zeroext i1 @"objc_msgSend$isMainThread"(ptr noundef %14, ptr noundef undef)
  br i1 %15, label %24, label %16

16:                                               ; preds = %13
  %17 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 0
  store ptr @_NSConcreteStackBlock, ptr %17, align 8
  %18 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 1
  store i32 -1040187392, ptr %18, align 8
  %19 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 2
  store i32 0, ptr %19, align 4
  %20 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 3
  store ptr @__com_codename1_Fix_uikitGuarded___block_invoke, ptr %20, align 8
  %21 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 4
  store ptr @"__block_descriptor_40_e8_32o_e5_v8\01?0l", ptr %21, align 8
  %22 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 5
  %23 = load ptr, ptr %2, align 8
  store ptr %23, ptr %22, align 8
  call void @dispatch_async(ptr noundef @_dispatch_main_q, ptr noundef %3) #9
  br label %26

24:                                               ; preds = %13
  %25 = load ptr, ptr %2, align 8
  call void @"objc_msgSend$setNeedsLayout"(ptr noundef %25, ptr noundef undef)
  br label %26

26:                                               ; preds = %24, %16
  ret void
}

declare ptr @"objc_msgSend$isMainThread"(ptr, ptr, ...)

; Function Attrs: nounwind willreturn memory(read)
declare ptr @dispatch_get_specific(ptr noundef) #5

; Function Attrs: nounwind
declare void @dispatch_async(ptr noundef, ptr noundef) #3

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @__com_codename1_Fix_uikitGuarded___block_invoke(ptr noundef %0) #6 {
  %2 = alloca ptr, align 8
  %3 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  store ptr %0, ptr %3, align 8
  %4 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %0, i32 0, i32 5
  %5 = load ptr, ptr %4, align 8
  call void @"objc_msgSend$paint"(ptr noundef %5, ptr noundef undef)
  ret void
}

; Function Attrs: noinline ssp uwtable(sync)
define linkonce_odr hidden void @__copy_helper_block_e8_32o(ptr noundef %0, ptr noundef %1) unnamed_addr #7 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %5 = load ptr, ptr %4, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %5, i32 0, i32 5
  %8 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %6, i32 0, i32 5
  %9 = load ptr, ptr %7, align 8
  call void @_Block_object_assign(ptr %8, ptr %9, i32 3) #9
  ret void
}

declare void @_Block_object_assign(ptr noundef, ptr noundef, i32 noundef) #8

; Function Attrs: noinline ssp uwtable(sync)
define linkonce_odr hidden void @__destroy_helper_block_e8_32o(ptr noundef %0) unnamed_addr #7 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 5
  %5 = load ptr, ptr %4, align 8
  call void @_Block_object_dispose(ptr %5, i32 3) #9
  ret void
}

declare void @_Block_object_dispose(ptr noundef, i32 noundef) #8

declare ptr @"objc_msgSend$setNeedsLayout"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_uikitSafe__() #1 {
  %1 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.2", align 8
  %2 = call ptr @"objc_msgSend$redColor"(ptr noundef %1, ptr noundef undef)
  %3 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.3", align 8
  %4 = call ptr @"objc_msgSend$imageNamed:"(ptr noundef %3, ptr noundef undef, ptr noundef @_unnamed_cfstring_)
  ret void
}

declare ptr @"objc_msgSend$redColor"(ptr, ptr, ...)

declare ptr @"objc_msgSend$imageNamed:"(ptr, ptr, ...)

attributes #0 = { "objc_arc_inert" }
attributes #1 = { noinline optnone ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #2 = { noinline nounwind optnone ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #3 = { nounwind "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #4 = { "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #5 = { nounwind willreturn memory(read) "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #6 = { noinline optnone ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #7 = { noinline ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #8 = { "frame-pointer"="non-leaf" "no-trapping-math"="true" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #9 = { nounwind }
attributes #10 = { nounwind willreturn memory(read) }

!llvm.module.flags = !{!0, !1, !2, !3, !4, !5, !6, !7, !8, !9, !10}
!llvm.ident = !{!11}

!0 = !{i32 2, !"SDK Version", [2 x i32] [i32 27, i32 0]}
!1 = !{i32 1, !"Objective-C Version", i32 2}
!2 = !{i32 1, !"Objective-C Image Info Version", i32 0}
!3 = !{i32 1, !"Objective-C Image Info Section", !"__DATA,__objc_imageinfo,regular,no_dead_strip"}
!4 = !{i32 1, !"Objective-C Garbage Collection", i8 0}
!5 = !{i32 1, !"Objective-C Class Properties", i32 64}
!6 = !{i32 1, !"Objective-C Enforce ClassRO Pointer Signing", i8 0}
!7 = !{i32 1, !"wchar_size", i32 4}
!8 = !{i32 8, !"PIC Level", i32 2}
!9 = !{i32 7, !"uwtable", i32 1}
!10 = !{i32 7, !"frame-pointer", i32 1}
!11 = !{!"Apple clang version 21.0.0 (clang-2100.3.34.2)"}
!12 = distinct !{!12, !13}
!13 = !{!"llvm.loop.mustprogress"}
!14 = distinct !{!14, !13}
