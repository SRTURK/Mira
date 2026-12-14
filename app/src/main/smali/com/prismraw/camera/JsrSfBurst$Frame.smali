# SPDX-License-Identifier: GPL-3.0-only
# JCam 10.1 sharpness subset for Mira, 2026-12-14.
.class final Lcom/prismraw/camera/JsrSfBurst$Frame;
.super Ljava/lang/Object;
.source "JsrSfBurst.java"


# annotations


.annotation system Ldalvik/annotation/InnerClass;
    accessFlags = 0x18
    name = "Frame"
.end annotation


# instance fields
.field final format:I

.field final height:I

.field final pixels:Ljava/nio/ByteBuffer;

.field final stored:Ljava/io/File;

.field final width:I


# direct methods
.method constructor <init>(Landroid/media/Image;Ljava/io/File;)V
    .locals 10
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .line 29
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V

    .line 30
    invoke-virtual {p1}, Landroid/media/Image;->getWidth()I

    move-result v0

    iput v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    .line 31
    invoke-virtual {p1}, Landroid/media/Image;->getHeight()I

    move-result v0

    iput v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    .line 32
    invoke-virtual {p1}, Landroid/media/Image;->getFormat()I

    move-result v0

    iput v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->format:I

    .line 33
    invoke-virtual {p1}, Landroid/media/Image;->getPlanes()[Landroid/media/Image$Plane;

    move-result-object v0

    const/4 v1, 0x0

    aget-object v0, v0, v1

    .line 34
    iget v2, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->format:I

    const/16 v3, 0x25

    const/4 v4, 0x2

    if-ne v2, v3, :cond_0

    iget v2, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    div-int/lit8 v2, v2, 0x4

    mul-int/lit8 v2, v2, 0x5

    goto :goto_0

    :cond_0
    iget v2, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    mul-int/2addr v2, v4

    .line 35
    :goto_0
    invoke-virtual {v0}, Landroid/media/Image$Plane;->getRowStride()I

    move-result v3

    .line 36
    invoke-virtual {v0}, Landroid/media/Image$Plane;->getBuffer()Ljava/nio/ByteBuffer;

    move-result-object v5

    invoke-virtual {v5}, Ljava/nio/ByteBuffer;->slice()Ljava/nio/ByteBuffer;

    move-result-object v5

    .line 37
    if-lt v3, v2, :cond_8

    iget v6, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    add-int/lit8 v6, v6, -0x1

    int-to-long v6, v6

    int-to-long v8, v3

    mul-long/2addr v6, v8

    int-to-long v8, v2

    add-long/2addr v6, v8

    invoke-virtual {v5}, Ljava/nio/ByteBuffer;->remaining()I

    move-result v8

    int-to-long v8, v8

    cmp-long v6, v6, v8

    if-gtz v6, :cond_8

    iget v6, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->format:I

    const/16 v7, 0x20

    if-ne v6, v7, :cond_1

    .line 38
    invoke-virtual {v0}, Landroid/media/Image$Plane;->getPixelStride()I

    move-result v0

    if-ne v0, v4, :cond_8

    .line 41
    :cond_1
    const/4 v0, 0x0

    if-eqz p2, :cond_5

    .line 42
    new-instance v4, Ljava/io/File;

    new-instance v6, Ljava/lang/StringBuilder;

    invoke-direct {v6}, Ljava/lang/StringBuilder;-><init>()V

    invoke-virtual {p1}, Landroid/media/Image;->getTimestamp()J

    move-result-wide v7

    invoke-virtual {v6, v7, v8}, Ljava/lang/StringBuilder;->append(J)Ljava/lang/StringBuilder;

    move-result-object p1

    const-string v6, ".raw"

    invoke-virtual {p1, v6}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object p1

    invoke-virtual {p1}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;

    move-result-object p1

    invoke-direct {v4, p2, p1}, Ljava/io/File;-><init>(Ljava/io/File;Ljava/lang/String;)V

    iput-object v4, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->stored:Ljava/io/File;

    .line 43
    iput-object v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->pixels:Ljava/nio/ByteBuffer;

    .line 44
    new-instance p1, Ljava/io/FileOutputStream;

    iget-object p2, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->stored:Ljava/io/File;

    invoke-direct {p1, p2}, Ljava/io/FileOutputStream;-><init>(Ljava/io/File;)V

    .line 45
    :try_start_0
    invoke-virtual {p1}, Ljava/io/FileOutputStream;->getChannel()Ljava/nio/channels/FileChannel;

    move-result-object p2

    .line 46
    if-ne v3, v2, :cond_2

    .line 47
    iget v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    mul-int/2addr v2, v0

    invoke-virtual {v5, v2}, Ljava/nio/ByteBuffer;->limit(I)Ljava/nio/ByteBuffer;

    .line 48
    :goto_1
    invoke-virtual {v5}, Ljava/nio/ByteBuffer;->hasRemaining()Z

    move-result v0

    if-eqz v0, :cond_4

    invoke-virtual {p2, v5}, Ljava/nio/channels/FileChannel;->write(Ljava/nio/ByteBuffer;)I

    goto :goto_1

    .line 50
    :cond_2
    nop

    :goto_2
    iget v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    if-ge v1, v0, :cond_4

    .line 51
    mul-int v0, v1, v3

    add-int v4, v0, v2

    invoke-virtual {v5, v4}, Ljava/nio/ByteBuffer;->limit(I)Ljava/nio/ByteBuffer;

    .line 52
    invoke-virtual {v5, v0}, Ljava/nio/ByteBuffer;->position(I)Ljava/nio/ByteBuffer;

    .line 53
    :goto_3
    invoke-virtual {v5}, Ljava/nio/ByteBuffer;->hasRemaining()Z

    move-result v0

    if-eqz v0, :cond_3

    invoke-virtual {p2, v5}, Ljava/nio/channels/FileChannel;->write(Ljava/nio/ByteBuffer;)I
    :try_end_0
    .catchall {:try_start_0 .. :try_end_0} :catchall_0

    goto :goto_3

    .line 50
    :cond_3
    add-int/lit8 v1, v1, 0x1

    goto :goto_2

    .line 56
    :cond_4
    invoke-virtual {p1}, Ljava/io/FileOutputStream;->close()V

    .line 57
    return-void

    .line 44
    :catchall_0
    move-exception p2

    :try_start_1
    invoke-virtual {p1}, Ljava/io/FileOutputStream;->close()V
    :try_end_1
    .catchall {:try_start_1 .. :try_end_1} :catchall_1

    goto :goto_4

    :catchall_1
    move-exception p1

    invoke-virtual {p2, p1}, Ljava/lang/Throwable;->addSuppressed(Ljava/lang/Throwable;)V

    :goto_4
    throw p2

    .line 59
    :cond_5
    iput-object v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->stored:Ljava/io/File;

    .line 60
    iget p1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    mul-int/2addr p1, v2

    invoke-static {p1}, Ljava/nio/ByteBuffer;->allocateDirect(I)Ljava/nio/ByteBuffer;

    move-result-object p1

    iput-object p1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->pixels:Ljava/nio/ByteBuffer;

    .line 61
    if-ne v3, v2, :cond_6

    .line 62
    iget p1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    mul-int/2addr v2, p1

    invoke-virtual {v5, v2}, Ljava/nio/ByteBuffer;->limit(I)Ljava/nio/ByteBuffer;

    .line 63
    iget-object p1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->pixels:Ljava/nio/ByteBuffer;

    invoke-virtual {p1, v5}, Ljava/nio/ByteBuffer;->put(Ljava/nio/ByteBuffer;)Ljava/nio/ByteBuffer;

    goto :goto_6

    .line 65
    :cond_6
    nop

    :goto_5
    iget p1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    if-ge v1, p1, :cond_7

    .line 66
    mul-int p1, v1, v3

    add-int p2, p1, v2

    invoke-virtual {v5, p2}, Ljava/nio/ByteBuffer;->limit(I)Ljava/nio/ByteBuffer;

    .line 67
    invoke-virtual {v5, p1}, Ljava/nio/ByteBuffer;->position(I)Ljava/nio/ByteBuffer;

    .line 68
    iget-object p1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->pixels:Ljava/nio/ByteBuffer;

    invoke-virtual {p1, v5}, Ljava/nio/ByteBuffer;->put(Ljava/nio/ByteBuffer;)Ljava/nio/ByteBuffer;

    .line 65
    add-int/lit8 v1, v1, 0x1

    goto :goto_5

    .line 71
    :cond_7
    :goto_6
    iget-object p1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->pixels:Ljava/nio/ByteBuffer;

    invoke-virtual {p1}, Ljava/nio/ByteBuffer;->flip()Ljava/nio/ByteBuffer;

    .line 72
    return-void

    .line 39
    :cond_8
    new-instance p1, Ljava/io/IOException;

    const-string p2, "RAW \u884c\u683c\u5f0f\u4e0d\u5b8c\u6574"

    invoke-direct {p1, p2}, Ljava/io/IOException;-><init>(Ljava/lang/String;)V

    throw p1
.end method


# virtual methods
.method packed()Ljava/nio/ByteBuffer;
    .locals 8
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .line 75
    iget-object v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->pixels:Ljava/nio/ByteBuffer;

    if-eqz v0, :cond_0

    iget-object v0, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->pixels:Ljava/nio/ByteBuffer;

    invoke-virtual {v0}, Ljava/nio/ByteBuffer;->asReadOnlyBuffer()Ljava/nio/ByteBuffer;

    move-result-object v0

    return-object v0

    .line 76
    :cond_0
    new-instance v0, Ljava/io/FileInputStream;

    iget-object v1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->stored:Ljava/io/File;

    invoke-direct {v0, v1}, Ljava/io/FileInputStream;-><init>(Ljava/io/File;)V

    .line 77
    :try_start_0
    invoke-virtual {v0}, Ljava/io/FileInputStream;->getChannel()Ljava/nio/channels/FileChannel;

    move-result-object v2

    .line 78
    sget-object v3, Ljava/nio/channels/FileChannel$MapMode;->READ_ONLY:Ljava/nio/channels/FileChannel$MapMode;

    invoke-virtual {v2}, Ljava/nio/channels/FileChannel;->size()J

    move-result-wide v6

    const-wide/16 v4, 0x0

    invoke-virtual/range {v2 .. v7}, Ljava/nio/channels/FileChannel;->map(Ljava/nio/channels/FileChannel$MapMode;JJ)Ljava/nio/MappedByteBuffer;

    move-result-object v1
    :try_end_0
    .catchall {:try_start_0 .. :try_end_0} :catchall_0

    .line 79
    invoke-virtual {v0}, Ljava/io/FileInputStream;->close()V

    .line 78
    return-object v1

    .line 76
    :catchall_0
    move-exception v1

    :try_start_1
    invoke-virtual {v0}, Ljava/io/FileInputStream;->close()V
    :try_end_1
    .catchall {:try_start_1 .. :try_end_1} :catchall_1

    goto :goto_0

    :catchall_1
    move-exception v0

    invoke-virtual {v1, v0}, Ljava/lang/Throwable;->addSuppressed(Ljava/lang/Throwable;)V

    :goto_0
    throw v1
.end method

.method unpacked()Ljava/nio/ByteBuffer;
    .locals 4
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .line 83
    invoke-virtual {p0}, Lcom/prismraw/camera/JsrSfBurst$Frame;->packed()Ljava/nio/ByteBuffer;

    move-result-object v0

    .line 84
    iget v1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->format:I

    const/16 v2, 0x25

    if-ne v1, v2, :cond_0

    iget v1, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    iget v2, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->height:I

    iget v3, p0, Lcom/prismraw/camera/JsrSfBurst$Frame;->width:I

    div-int/lit8 v3, v3, 0x4

    mul-int/lit8 v3, v3, 0x5

    invoke-static {v0, v1, v2, v3}, Lcom/prismraw/camera/RawStore;->unpackRaw10(Ljava/nio/ByteBuffer;III)Ljava/nio/ByteBuffer;

    move-result-object v0

    :cond_0
    return-object v0
.end method
