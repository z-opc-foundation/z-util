package com.zifang.util.db.framework;

public class Post {

    private Long id;
    private Long blogId;
    private String title;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBlogId() { return blogId; }
    public void setBlogId(Long blogId) { this.blogId = blogId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
}
